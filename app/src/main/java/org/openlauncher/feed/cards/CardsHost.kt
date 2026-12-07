package org.openlauncher.feed.cards

import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.openlauncher.Launcher
import org.openlauncher.app
import org.openlauncher.feed.CardStyle
import org.openlauncher.feed.media.MediaSources

/**
 * Keeps [view] (a vertical list) filled with the cards whose rules match on [surface] right now.
 * Re-evaluates when the card list, the playing media or the minute changes, while attached.
 *
 * Drawer and search use it as:
 * ```
 * val cards = CardsHost(launcher, CardSurface.DRAWER, FeedColors.cardStyleFor(launcher, ThemeSurface.DRAWER))
 * container.addView(cards.view)
 * ```
 */
class CardsHost(private val launcher: Launcher, val surface: CardSurface, style: CardStyle) {
    private val dp = launcher.resources.displayMetrics.density
    private val repo = CardRepository.get(launcher)
    private val media = MediaSources.get(launcher)
    private var env = CardEnv(launcher, surface, style, media)
    private var scope: CoroutineScope? = null
    private val views = LinkedHashMap<String, BaseCardView>()

    /** Called with the number of card views after each re-evaluation (some may hide themselves). */
    var onCardsChanged: ((count: Int) -> Unit)? = null

    val view = LinearLayout(launcher).apply {
        orientation = LinearLayout.VERTICAL
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = attach()
            override fun onViewDetachedFromWindow(v: View) = detach()
        })
    }

    var style: CardStyle = style
        set(value) {
            if (field == value) return
            field = value
            env = CardEnv(launcher, surface, value, media)
            views.clear()
            view.removeAllViews()
            recompute()
        }

    private fun attach() {
        if (scope != null) return
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        media.start()
        val minute = flow {
            while (true) {
                emit(System.currentTimeMillis() / 60_000)
                delay(60_000 - System.currentTimeMillis() % 60_000 + 50)
            }
        }
        s.launch {
            combine(
                repo.cards,
                media.media.map { it?.packageName }.distinctUntilChanged(),
                launcher.app.apps.apps,
                minute,
            ) { _, _, _, _ -> }.collect { recompute() }
        }
    }

    private fun detach() {
        scope?.cancel()
        scope = null
        media.stop()
    }

    /** Re-evaluates rules and reloads card content (call when the hosting surface is shown). */
    fun refresh() {
        recompute()
        views.values.forEach { it.reload() }
    }

    private fun recompute() {
        val cards = repo.cardsFor(surface, media.media.value?.packageName)
        val wanted = cards.map { it.id }
        // Reuse views whose card definition is unchanged so playing media and scroll positions survive.
        val next = LinkedHashMap<String, BaseCardView>()
        for (card in cards) {
            val old = views[card.id]
            next[card.id] = if (old != null && old.card == card) old else CardViews.create(env, card)
        }
        val unchanged = views.keys.toList() == wanted && wanted.all { views[it] === next[it] }
        views.clear()
        views.putAll(next)
        if (!unchanged) {
            view.removeAllViews()
            val gap = (12 * dp).toInt()
            for (v in next.values) {
                view.addView(v, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = gap })
            }
        }
        onCardsChanged?.invoke(next.size)
    }
}
