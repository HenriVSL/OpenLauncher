package org.openlauncher.feed.cards

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.Surface
import org.openlauncher.app
import org.openlauncher.feed.CardStyle
import org.openlauncher.feed.media.MediaInfo
import org.openlauncher.feed.media.MediaSource
import org.openlauncher.feed.settings.FeedSettingsActivity
import org.openlauncher.model.AppInfo
import org.openlauncher.ui.IconView
import org.openlauncher.util.AppActions
import kotlin.math.roundToInt

/** What a card view needs from the surface hosting it. */
class CardEnv(
    val launcher: Launcher,
    val surface: CardSurface,
    val style: CardStyle,
    val media: MediaSource,
)

object CardViews {
    fun create(env: CardEnv, card: Card): BaseCardView = when (card.type) {
        CardType.MEDIA -> MediaCardView(env, card)
        CardType.GAMES -> GamesCardView(env, card)
        CardType.PHOTOS -> ImagesCardView(env, card, screenshots = false)
        CardType.SCREENSHOTS -> ImagesCardView(env, card, screenshots = true)
        CardType.MAP_LOCATIONS -> PlacesCardView(env, card)
    }

    fun titleRes(type: CardType): Int = when (type) {
        CardType.MEDIA -> R.string.feed_card_media
        CardType.GAMES -> R.string.feed_card_games
        CardType.PHOTOS -> R.string.feed_card_photos
        CardType.SCREENSHOTS -> R.string.feed_card_screenshots
        CardType.MAP_LOCATIONS -> R.string.feed_card_places
    }

    fun title(context: Context, card: Card): String =
        card.string(Card.KEY_TITLE)?.takeIf { it.isNotBlank() } ?: context.getString(titleRes(card.type))
}

/**
 * A rounded card panel with a title row and a gear button (opens the card's gear page). Subclasses
 * fill [body] and hide themselves (GONE) when they have nothing to show. A coroutine [scope] lives
 * while the view is attached.
 */
abstract class BaseCardView(protected val env: CardEnv, val card: Card) : LinearLayout(env.launcher) {
    protected val dp = resources.displayMetrics.density
    protected val style = env.style
    protected val titleView = TextView(context)
    protected val headerRow = LinearLayout(context)
    protected val body = LinearLayout(context)
    protected var scope: CoroutineScope? = null
        private set

    init {
        orientation = VERTICAL
        val pad = px(16)
        setPadding(pad, px(8), px(8), pad)
        background = GradientDrawable().apply {
            cornerRadius = style.cornerRadiusDp * dp
            setColor(style.cardBackground)
        }
        headerRow.orientation = HORIZONTAL
        headerRow.gravity = Gravity.CENTER_VERTICAL
        titleView.text = CardViews.title(context, card)
        titleView.setTextColor(style.textSecondary)
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        titleView.maxLines = 1
        titleView.ellipsize = TextUtils.TruncateAt.END
        headerRow.addView(titleView, LayoutParams(0, WRAP_CONTENT, 1f))
        headerRow.addView(iconButton(R.drawable.feed_ic_settings, R.string.feed_card_settings, style.textSecondary, 40, 20) {
            AppActions.startIntent(context, FeedSettingsActivity.cardIntent(context, card.id), it)
        })
        addView(headerRow, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        body.orientation = VERTICAL
        addView(body, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { marginEnd = px(8) })
    }

    protected fun px(v: Int): Int = (v * dp).roundToInt()

    protected fun iconButton(res: Int, desc: Int, tint: Int, sizeDp: Int, iconDp: Int, onClick: (View) -> Unit): ImageView =
        ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, res))
            imageTintList = ColorStateList.valueOf(tint)
            contentDescription = context.getString(desc)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            val p = px((sizeDp - iconDp) / 2)
            setPadding(p, p, p, p)
            layoutParams = LayoutParams(px(sizeDp), px(sizeDp))
            val tv = TypedValue()
            if (context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)) setBackgroundResource(tv.resourceId)
            setOnClickListener(onClick)
        }

    protected fun message(text: CharSequence, action: CharSequence? = null, onAction: (() -> Unit)? = null): View =
        LinearLayout(context).apply {
            orientation = VERTICAL
            addView(TextView(context).apply {
                this.text = text
                setTextColor(style.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, px(4), 0, px(4))
            })
            if (action != null) addView(TextView(context).apply {
                this.text = action
                setTextColor(style.accent)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, px(8), px(8), px(4))
                setOnClickListener { onAction?.invoke() }
            })
        }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        onAttached()
    }

    override fun onDetachedFromWindow() {
        onDetached()
        scope?.cancel()
        scope = null
        super.onDetachedFromWindow()
    }

    protected open fun onAttached() {}
    protected open fun onDetached() {}

    /** Re-reads content that may have changed (photos taken, apps installed). */
    open fun reload() {}
}

/** Now playing: artwork, title, artist, previous / play-pause / next, seek bar, Search and Share. */
class MediaCardView(env: CardEnv, card: Card) : BaseCardView(env, card) {
    private val compact = card.bool(Card.KEY_COMPACT, false)
    private val artwork = ImageView(context)
    private val title = TextView(context)
    private val artist = TextView(context)
    private val playPause: ImageView
    private val seek = SeekBar(context)
    private var current: MediaInfo? = null
    private var userSeeking = false
    private val ticker = object : Runnable {
        override fun run() {
            updatePosition()
            if (current?.isPlaying == true) postDelayed(this, 1000)
        }
    }

    init {
        visibility = GONE
        val artSize = px(if (compact) 48 else 72)
        artwork.scaleType = ImageView.ScaleType.CENTER_CROP
        artwork.clipToOutline = true
        artwork.background = GradientDrawable().apply { cornerRadius = 10 * dp; setColor(ColorUtils.setAlphaComponent(style.text, 0x1F)) }
        title.setTextColor(style.text)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 15f else 17f)
        title.maxLines = 1
        title.ellipsize = TextUtils.TruncateAt.END
        artist.setTextColor(style.textSecondary)
        artist.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        artist.maxLines = 1
        artist.ellipsize = TextUtils.TruncateAt.END

        val texts = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(px(12), 0, px(4), 0)
            addView(title)
            addView(artist)
            setOnClickListener { openApp() }
        }
        val top = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(artwork, LayoutParams(artSize, artSize))
            addView(texts, LayoutParams(0, WRAP_CONTENT, 1f))
        }
        artwork.setOnClickListener { openApp() }
        val prev = iconButton(R.drawable.feed_ic_previous, R.string.feed_media_previous, style.text, 48, 28) { env.media.previous() }
        playPause = iconButton(R.drawable.feed_ic_play, R.string.feed_media_play, style.text, 48, 32) {
            if (current?.isPlaying == true) env.media.pause() else env.media.play()
        }
        val next = iconButton(R.drawable.feed_ic_next, R.string.feed_media_next, style.text, 48, 28) { env.media.next() }
        val actions = buildList {
            if (card.bool(Card.KEY_SEARCH_BUTTON, true)) add(iconButton(R.drawable.feed_ic_search, R.string.feed_media_search, style.textSecondary, 44, 22) { search() })
            if (card.bool(Card.KEY_SHARE_BUTTON, true)) add(iconButton(R.drawable.feed_ic_share, R.string.feed_media_share, style.textSecondary, 44, 22) { share() })
        }
        if (compact) {
            top.addView(prev); top.addView(playPause); top.addView(next)
            actions.forEach { top.addView(it) }
            body.addView(top)
        } else {
            body.addView(top)
            seek.progressTintList = ColorStateList.valueOf(style.accent)
            seek.thumbTintList = ColorStateList.valueOf(style.accent)
            seek.progressBackgroundTintList = ColorStateList.valueOf(style.textSecondary)
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, progress: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(s: SeekBar) { userSeeking = true }
                override fun onStopTrackingTouch(s: SeekBar) {
                    userSeeking = false
                    env.media.seekTo(s.progress.toLong())
                }
            })
            body.addView(seek, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(8) })
            val controls = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(prev); addView(playPause); addView(next)
                addView(View(context), LayoutParams(0, 1, 1f))
                actions.forEach { addView(it) }
            }
            body.addView(controls, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    override fun onAttached() {
        env.media.start()
        scope?.launch { env.media.media.collect { bind(it) } }
    }

    override fun onDetached() {
        removeCallbacks(ticker)
        env.media.stop()
    }

    private fun bind(m: MediaInfo?) {
        current = m
        removeCallbacks(ticker)
        if (m == null || !card.conditions.mediaCounts(m.packageName)) {
            visibility = GONE
            return
        }
        visibility = VISIBLE
        val appLabel = env.launcher.app.apps.findByPackage(m.packageName).firstOrNull()?.label
        titleView.text = if (appLabel != null) context.getString(R.string.feed_media_now_playing_in, appLabel) else CardViews.title(context, card)
        title.text = m.title
        artist.text = m.artist.orEmpty()
        artist.visibility = if (m.artist.isNullOrBlank()) GONE else VISIBLE
        if (m.artwork != null) artwork.setImageBitmap(m.artwork) else artwork.setImageDrawable(
            runCatching { context.packageManager.getApplicationIcon(m.packageName) }.getOrNull()
        )
        playPause.setImageDrawable(ContextCompat.getDrawable(context, if (m.isPlaying) R.drawable.feed_ic_pause else R.drawable.feed_ic_play))
        playPause.contentDescription = context.getString(if (m.isPlaying) R.string.feed_media_pause else R.string.feed_media_play)
        val seekable = m.durationMs > 0
        seek.visibility = if (seekable) VISIBLE else GONE
        seek.isEnabled = m.canSeek
        if (seekable) seek.max = m.durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        updatePosition()
        if (m.isPlaying) postDelayed(ticker, 1000)
    }

    private fun updatePosition() {
        val m = current ?: return
        if (userSeeking || m.durationMs <= 0) return
        seek.progress = m.positionAt(SystemClock.elapsedRealtime()).toInt()
    }

    private fun openApp() {
        val pkg = current?.packageName ?: return
        val app = env.launcher.app.apps.findByPackage(pkg).firstOrNull()
        if (app != null) AppActions.launch(context, app.key, artwork)
        else context.packageManager.getLaunchIntentForPackage(pkg)?.let { AppActions.startIntent(context, it, artwork) }
    }

    private fun search() {
        val m = current ?: return
        env.launcher.search.open(listOfNotNull(m.title, m.artist).joinToString(" "))
    }

    private fun share() {
        val m = current ?: return
        val text = listOfNotNull(m.title, m.artist?.takeIf { it.isNotBlank() }).joinToString(" – ")
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        AppActions.startIntent(context, Intent.createChooser(send, null))
    }
}

/** Grid of icon views; shared by the Games card. */
private fun BaseCardView.appGrid(env: CardEnv, apps: List<AppInfo>, columns: Int): View {
    val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    apps.chunked(columns).forEach { rowApps ->
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for (i in 0 until columns) {
            val a = rowApps.getOrNull(i)
            val v: View = if (a == null) View(context) else IconView(context).apply {
                useSurfaceStyle(env.style.text)
                bind(context.app.icons.get(a.key), a.label)
                setPadding(0, (8 * resources.displayMetrics.density).toInt(), 0, (4 * resources.displayMetrics.density).toInt())
                setOnClickListener { AppActions.launch(context, a.key, it) }
                setOnLongClickListener { env.launcher.popup.showForApp(a, it, Surface.DRAWER); true }
            }
            row.addView(v, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        grid.addView(row)
    }
    return grid
}

/** Installed games (ApplicationInfo.CATEGORY_GAME), most used first. */
class GamesCardView(env: CardEnv, card: Card) : BaseCardView(env, card) {
    init { reload() }

    override fun reload() {
        val app = context.app
        val hidden = app.hiddenApps.hidden.value
        val games = app.apps.apps.value
            .filter { it.category == ApplicationInfo.CATEGORY_GAME && it.key !in hidden && card.conditions.allowsApp(it.packageName) }
            .sortedWith(compareByDescending<AppInfo> { app.usage.score(it.key.flatten()) }.thenBy { it.label.lowercase() })
            .take(MAX)
        body.removeAllViews()
        visibility = if (games.isEmpty()) GONE else VISIBLE
        if (games.isNotEmpty()) body.addView(appGrid(env, games, COLUMNS))
    }

    companion object {
        private const val COLUMNS = 5
        private const val MAX = 10
    }
}

/** A horizontal strip of the most recent photos or screenshots. */
class ImagesCardView(env: CardEnv, card: Card, private val screenshots: Boolean) : BaseCardView(env, card) {
    private val strip = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val scroller = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(strip)
    }

    override fun onAttached() = reload()

    override fun reload() {
        val s = scope ?: return
        val limit = card.int(Card.KEY_COUNT, Card.DEFAULT_IMAGE_COUNT).coerceIn(1, 30)
        if (!RecentImages.hasAccess(context)) {
            body.removeAllViews()
            body.addView(message(context.getString(R.string.feed_images_no_access), context.getString(R.string.feed_allow_access)) {
                AppActions.startIntent(context, FeedSettingsActivity.cardIntent(context, card.id))
            })
            visibility = VISIBLE
            return
        }
        val size = px(96)
        s.launch {
            val thumbs = withContext(Dispatchers.IO) {
                RecentImages.query(context, screenshots, limit).mapNotNull { uri -> RecentImages.thumbnail(context, uri, size)?.let { uri to it } }
            }
            strip.removeAllViews()
            for ((uri, bmp) in thumbs) {
                strip.addView(ImageView(context).apply {
                    setImageBitmap(bmp)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    clipToOutline = true
                    background = GradientDrawable().apply { cornerRadius = 12 * dp; setColor(0x22000000) }
                    contentDescription = context.getString(if (screenshots) R.string.feed_card_screenshots else R.string.feed_card_photos)
                    setOnClickListener { open(uri, it) }
                }, LayoutParams(size, size).apply { marginEnd = px(8) })
            }
            body.removeAllViews()
            if (thumbs.isEmpty()) {
                visibility = GONE
            } else {
                body.addView(scroller, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(4) })
                visibility = VISIBLE
            }
        }
    }

    private fun open(uri: Uri, v: View) {
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        AppActions.startIntent(context, view, v)
    }
}

/** Favourite places with a geo: navigation shortcut each. */
class PlacesCardView(env: CardEnv, card: Card) : BaseCardView(env, card) {
    init {
        val places = card.places
        if (places.isEmpty()) {
            body.addView(message(context.getString(R.string.feed_places_empty), context.getString(R.string.feed_places_add)) {
                AppActions.startIntent(context, FeedSettingsActivity.cardIntent(context, card.id))
            })
        }
        for (p in places) {
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = px(48)
                val tv = TypedValue()
                if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) setBackgroundResource(tv.resourceId)
                setOnClickListener { AppActions.startIntent(context, Intent(Intent.ACTION_VIEW, PlaceUris.navigation(p)), it) }
            }
            row.addView(ImageView(context).apply {
                setImageDrawable(ContextCompat.getDrawable(context, R.drawable.feed_ic_place))
                imageTintList = ColorStateList.valueOf(style.accent)
            }, LayoutParams(px(24), px(24)).apply { marginEnd = px(16) })
            row.addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addView(TextView(context).apply {
                    text = p.name
                    setTextColor(style.text)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                if (p.name != p.query) addView(TextView(context).apply {
                    text = p.query
                    setTextColor(style.textSecondary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
            }, LayoutParams(0, WRAP_CONTENT, 1f))
            body.addView(row, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }
}

/** geo: URIs for places (handled by any maps app). */
object PlaceUris {
    private val LAT_LNG = Regex("""^\s*(-?\d{1,2}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)\s*$""")

    /** "lat,lng" keeps the coordinates (with the name as label); anything else is a search query. */
    fun navigationString(name: String, query: String): String {
        val m = LAT_LNG.matchEntire(query)
        return if (m != null) {
            val (lat, lng) = m.destructured
            "geo:$lat,$lng?q=$lat,$lng(${encode(name)})"
        } else {
            "geo:0,0?q=${encode(query)}"
        }
    }

    fun navigation(p: Place): Uri = Uri.parse(navigationString(p.name, p.query))

    /** RFC 3986 percent-encoding (spaces as %20), like Uri.encode, but testable on the JVM. */
    fun encode(s: String): String {
        val sb = StringBuilder()
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            if ((c in 'a'.code..'z'.code) || (c in 'A'.code..'Z'.code) || (c in '0'.code..'9'.code) || c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code) {
                sb.append(c.toChar())
            } else {
                sb.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 0xF])
            }
        }
        return sb.toString()
    }
}
