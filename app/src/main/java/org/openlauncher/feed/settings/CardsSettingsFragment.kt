package org.openlauncher.feed.settings

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.text.format.DateFormat
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.feed.cards.Card
import org.openlauncher.feed.cards.CardRepository
import org.openlauncher.feed.cards.CardSurface
import org.openlauncher.feed.cards.CardTemplates
import org.openlauncher.feed.cards.CardType
import org.openlauncher.feed.cards.CardViews
import org.openlauncher.feed.cards.Place
import org.openlauncher.feed.cards.RecentImages
import org.openlauncher.feed.cards.Schedule
import org.openlauncher.feed.cards.TimeRange
import org.openlauncher.feed.media.MediaSources
import org.openlauncher.settings.framework.Attr
import org.openlauncher.settings.framework.dp
import org.openlauncher.settings.framework.themeColor
import java.util.Calendar

/**
 * Settings → Cards: the card list (add, remove, reorder) and each card's gear page (where, when,
 * and type options). Works inside the settings app (Screen with `fragment = { CardsSettingsFragment() }`)
 * and in [FeedSettingsActivity]. Pass [ARG_CARD_ID] to open one gear page directly, [ARG_ADD]
 * to start with the Add card dialog.
 */
class CardsSettingsFragment : Fragment() {

    private val repo by lazy { CardRepository.get(requireContext()) }
    private lateinit var frame: FrameLayout
    private var scroll: NestedScrollView? = null
    /** Card id of the open gear page, or null for the list. */
    private var editing: String? = null
    private val openedDirectly: Boolean get() = arguments?.getString(ARG_CARD_ID) != null

    private var onPermission: ((Boolean) -> Unit)? = null
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onPermission?.invoke(granted)
        onPermission = null
    }

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = showList()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        frame = FrameLayout(requireContext())
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)
        val restored = savedInstanceState?.getString(STATE_EDITING)
        val direct = arguments?.getString(ARG_CARD_ID)
        when {
            restored != null -> showCard(restored)
            direct != null -> showCard(direct)
            else -> showList()
        }
        if (savedInstanceState == null && arguments?.getBoolean(ARG_ADD) == true) frame.post { showAddDialog() }
        return frame
    }

    override fun onResume() {
        super.onResume()
        // Values may have changed in system screens (notification access, permissions).
        MediaSources.get(requireContext()).refresh()
        rebuild()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        editing?.let { outState.putString(STATE_EDITING, it) }
    }

    private fun setTitle(text: CharSequence) {
        (activity as? AppCompatActivity)?.supportActionBar?.title = text
    }

    private fun newPage(): LinearLayout {
        val ctx = requireContext()
        val content = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val s = NestedScrollView(ctx).apply {
            isFillViewport = true
            clipToPadding = false
            addView(content, ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        ViewCompat.setOnApplyWindowInsetsListener(s) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(left = bars.left, right = bars.right, bottom = bars.bottom + v.dp(16))
            insets
        }
        frame.removeAllViews()
        frame.addView(s, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        scroll = s
        return content
    }

    /** Re-renders the current page, keeping the scroll position. */
    private fun rebuild() {
        if (!::frame.isInitialized) return
        val y = scroll?.scrollY ?: 0
        val id = editing
        if (id != null) showCard(id) else showList()
        scroll?.post { scroll?.scrollTo(0, y) }
    }

    // ---- List ----

    private fun showList() {
        if (openedDirectly && editing != null) {
            requireActivity().finish()
            return
        }
        editing = null
        back.isEnabled = false
        setTitle(getString(R.string.feed_cards_title))
        val ctx = requireContext()
        val rows = SettingsRows(ctx, newPage())
        rows.info(getString(R.string.feed_cards_info))
        if (!ctx.app.prefs[Prefs.FEED_ENABLED]) rows.info(getString(R.string.feed_cards_feed_off))
        val cards = repo.cards.value
        if (cards.isEmpty()) rows.info(getString(R.string.feed_cards_empty))
        cards.forEachIndexed { i, card ->
            val up = rows.icon(R.drawable.feed_ic_up, getString(R.string.feed_move_up)) { repo.move(card.id, -1); rebuild() }
            val down = rows.icon(R.drawable.feed_ic_down, getString(R.string.feed_move_down)) { repo.move(card.id, 1); rebuild() }
            up.visibility = if (i > 0) View.VISIBLE else View.INVISIBLE
            down.visibility = if (i < cards.size - 1) View.VISIBLE else View.INVISIBLE
            val row = rows.action(CardViews.title(ctx, card), summary(ctx, card), rows.trailingIcons(up, down)) { showCard(card.id) }
            if (!card.enabled) row.title.alpha = 0.5f
        }
        rows.parent.addView(MaterialButton(ctx).apply {
            setText(R.string.feed_add_card)
            setIconResource(R.drawable.feed_ic_add)
            setOnClickListener { showAddDialog() }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = ctx.dp(16)
        })
    }

    private fun showAddDialog() {
        val ctx = context ?: return
        val types = CardTemplates.addable(repo.cards.value)
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.feed_add_card)
            .setItems(types.map { getString(CardViews.titleRes(it)) }.toTypedArray()) { _, which -> add(types[which]) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun add(type: CardType) {
        val card = repo.add(type)
        when (type) {
            // Photo access is requested only now, when a card that needs it is added.
            CardType.PHOTOS, CardType.SCREENSHOTS -> {
                if (RecentImages.hasAccess(requireContext())) rebuild()
                else requestPermission(RecentImages.permission) { rebuild() }
            }
            CardType.MAP_LOCATIONS -> {
                showCard(card.id)
                editPlace(card.id, null)
            }
            CardType.MEDIA -> showCard(card.id)
            CardType.GAMES -> rebuild()
        }
    }

    private fun requestPermission(p: String, then: (Boolean) -> Unit) {
        onPermission = then
        permission.launch(p)
    }

    // ---- Gear page ----

    private fun showCard(id: String) {
        val card = repo.find(id)
        if (card == null) {
            editing = null
            if (openedDirectly) requireActivity().finish() else showList()
            return
        }
        editing = id
        back.isEnabled = !openedDirectly
        val ctx = requireContext()
        setTitle(CardViews.title(ctx, card))
        val rows = SettingsRows(ctx, newPage())
        val media = card.type == CardType.MEDIA

        // Where
        rows.header(getString(R.string.feed_where))
        for (s in CardSurface.entries) {
            val title = getString(surfaceTitle(s, media))
            rows.checkbox(title, null, s in card.surfaces) { on ->
                val c = current(id) ?: return@checkbox
                repo.update(c.copy(surfaces = if (on) c.surfaces + s else c.surfaces - s))
            }
        }

        // When
        rows.header(getString(R.string.feed_when))
        if (media) {
            rows.info(getString(R.string.feed_when_media_info))
        } else {
            rows.switch(getString(R.string.feed_when_media), getString(R.string.feed_when_media_summary), card.conditions.requireMedia) { on, _ ->
                val c = current(id) ?: return@switch
                repo.update(c.copy(conditions = c.conditions.copy(requireMedia = on)))
            }
        }
        val schedule = card.conditions.schedule
        rows.switch(getString(R.string.feed_when_schedule), getString(R.string.feed_when_schedule_summary), schedule != null) { on, _ ->
            val c = current(id) ?: return@switch
            repo.update(c.copy(conditions = c.conditions.copy(schedule = if (on) Schedule(Schedule.ALL_DAYS, listOf(TimeRange.of(9, 0, 17, 0))) else null)))
            rebuild()
        }
        if (schedule != null) scheduleRows(rows, id, schedule)
        if (media || card.type == CardType.GAMES) {
            val excluded = card.conditions.excludedApps
            rows.action(getString(R.string.feed_disabled_apps), excludedSummary(ctx, excluded)) { pickExcluded(id) }
        }

        // Type options
        rows.header(getString(R.string.feed_card_options))
        rows.action(getString(R.string.feed_card_name), CardViews.title(ctx, card)) { editName(id) }
        when (card.type) {
            CardType.MEDIA -> mediaRows(rows, id, card)
            CardType.PHOTOS, CardType.SCREENSHOTS -> imageRows(rows, id, card)
            CardType.MAP_LOCATIONS -> placeRows(rows, id, card)
            CardType.GAMES -> rows.info(getString(R.string.feed_games_info))
        }

        rows.header(getString(R.string.feed_card_manage))
        rows.switch(getString(R.string.feed_card_enabled), null, card.enabled) { on, _ ->
            current(id)?.let { repo.update(it.copy(enabled = on)) }
        }
        rows.action(getString(R.string.feed_card_remove), null) {
            MaterialAlertDialogBuilder(ctx)
                .setMessage(getString(R.string.feed_card_remove_confirm, CardViews.title(ctx, card)))
                .setPositiveButton(R.string.feed_card_remove) { _, _ ->
                    repo.remove(id)
                    if (openedDirectly) requireActivity().finish() else showList()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }.title.setTextColor(ctx.themeColor(androidx.appcompat.R.attr.colorError))
    }

    private fun current(id: String): Card? = repo.find(id)

    private fun surfaceTitle(s: CardSurface, media: Boolean) = when (s) {
        CardSurface.FEED -> if (media) R.string.feed_where_feed_media else R.string.feed_where_feed
        CardSurface.DRAWER -> if (media) R.string.feed_where_drawer_media else R.string.feed_where_drawer
        CardSurface.SEARCH -> if (media) R.string.feed_where_search_media else R.string.feed_where_search
    }

    private fun scheduleRows(rows: SettingsRows, id: String, schedule: Schedule) {
        val ctx = rows.ctx
        // Day toggles, Monday first.
        val dayRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(ctx.dp(16), ctx.dp(4), ctx.dp(16), ctx.dp(8))
        }
        val names = dayNames()
        for (d in 1..7) {
            val on = d in schedule.days
            dayRow.addView(TextView(ctx).apply {
                text = names[d - 1]
                gravity = Gravity.CENTER
                setTextColor(if (on) ctx.themeColor(com.google.android.material.R.attr.colorOnPrimary) else ctx.themeColor(Attr.onSurfaceVariant))
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    if (on) setColor(ctx.themeColor(Attr.primary)) else setStroke(ctx.dp(1), ctx.themeColor(com.google.android.material.R.attr.colorOutline))
                }
                contentDescription = names[d - 1]
                setOnClickListener {
                    val c = current(id) ?: return@setOnClickListener
                    val s = c.conditions.schedule ?: return@setOnClickListener
                    val days = if (d in s.days) s.days - d else s.days + d
                    repo.update(c.copy(conditions = c.conditions.copy(schedule = s.copy(days = days))))
                    rebuild()
                }
            }, LinearLayout.LayoutParams(0, ctx.dp(40), 1f).apply { marginStart = ctx.dp(2); marginEnd = ctx.dp(2) })
        }
        rows.parent.addView(dayRow)
        if (schedule.days.isEmpty()) rows.info(getString(R.string.feed_schedule_no_days))

        schedule.ranges.forEachIndexed { i, r ->
            val remove = rows.icon(R.drawable.feed_ic_close, getString(R.string.feed_remove)) {
                updateRanges(id) { it.filterIndexed { j, _ -> j != i } }
            }
            rows.action(rangeText(ctx, r), if (r.crossesMidnight) getString(R.string.feed_range_overnight) else null, remove) {
                pickRange(r) { nr -> updateRanges(id) { list -> list.mapIndexed { j, old -> if (j == i) nr else old } } }
            }
        }
        if (schedule.ranges.isEmpty()) rows.info(getString(R.string.feed_schedule_all_day))
        rows.action(getString(R.string.feed_add_time_range), null) {
            pickRange(TimeRange.of(9, 0, 17, 0)) { nr -> updateRanges(id) { it + nr } }
        }
    }

    private fun updateRanges(id: String, f: (List<TimeRange>) -> List<TimeRange>) {
        val c = current(id) ?: return
        val s = c.conditions.schedule ?: return
        repo.update(c.copy(conditions = c.conditions.copy(schedule = s.copy(ranges = f(s.ranges)))))
        rebuild()
    }

    private fun pickRange(initial: TimeRange, onPicked: (TimeRange) -> Unit) {
        val ctx = requireContext()
        val is24 = DateFormat.is24HourFormat(ctx)
        TimePickerDialog(ctx, { _, sh, sm ->
            TimePickerDialog(ctx, { _, eh, em ->
                onPicked(TimeRange(sh * 60 + sm, eh * 60 + em))
            }, initial.end / 60, initial.end % 60, is24).apply { setTitle(R.string.feed_range_end) }.show()
        }, initial.start / 60, initial.start % 60, is24).apply { setTitle(R.string.feed_range_start) }.show()
    }

    private fun pickExcluded(id: String) {
        val ctx = requireContext()
        val card = current(id) ?: return
        val apps = ctx.app.apps.apps.value
            .filter { card.type != CardType.GAMES || it.category == android.content.pm.ApplicationInfo.CATEGORY_GAME }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
        if (apps.isEmpty()) return
        val checked = BooleanArray(apps.size) { apps[it].packageName in card.conditions.excludedApps }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.feed_disabled_apps)
            .setMultiChoiceItems(apps.map { it.label }.toTypedArray(), checked) { _, which, on -> checked[which] = on }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val c = current(id) ?: return@setPositiveButton
                val chosen = apps.filterIndexed { i, _ -> checked[i] }.mapTo(HashSet()) { it.packageName }
                // Keep exclusions of apps not listed (uninstalled for now).
                val keep = c.conditions.excludedApps.filterTo(HashSet()) { p -> apps.none { it.packageName == p } }
                repo.update(c.copy(conditions = c.conditions.copy(excludedApps = chosen + keep)))
                rebuild()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun excludedSummary(ctx: Context, pkgs: Set<String>): String {
        if (pkgs.isEmpty()) return getString(R.string.feed_disabled_apps_none)
        val labels = pkgs.map { p -> ctx.app.apps.findByPackage(p).firstOrNull()?.label ?: p }.sorted()
        return labels.joinToString(", ")
    }

    private fun editName(id: String) {
        val ctx = requireContext()
        val card = current(id) ?: return
        textDialog(getString(R.string.feed_card_name), listOf(Field(getString(R.string.feed_card_name), card.string(Card.KEY_TITLE).orEmpty(), CardViews.title(ctx, card.copy(settings = emptyMap()))))) { values ->
            val c = current(id) ?: return@textDialog
            repo.update(c.with(Card.KEY_TITLE, values[0].trim().ifEmpty { null }))
            rebuild()
        }
    }

    private fun mediaRows(rows: SettingsRows, id: String, card: Card) {
        val ctx = rows.ctx
        val granted = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
        rows.action(
            getString(R.string.feed_media_access),
            getString(if (granted) R.string.feed_media_access_granted else R.string.feed_media_access_missing),
        ) { openListenerSettings() }
        if (!granted) rows.info(getString(R.string.feed_media_access_explain))
        rows.switch(getString(R.string.feed_media_compact), null, card.bool(Card.KEY_COMPACT, false)) { on, _ ->
            current(id)?.let { repo.update(it.with(Card.KEY_COMPACT, on)) }
        }
        rows.switch(getString(R.string.feed_media_search_button), null, card.bool(Card.KEY_SEARCH_BUTTON, true)) { on, _ ->
            current(id)?.let { repo.update(it.with(Card.KEY_SEARCH_BUTTON, on)) }
        }
        rows.switch(getString(R.string.feed_media_share_button), null, card.bool(Card.KEY_SHARE_BUTTON, true)) { on, _ ->
            current(id)?.let { repo.update(it.with(Card.KEY_SHARE_BUTTON, on)) }
        }
    }

    private fun openListenerSettings() {
        val ctx = requireContext()
        val detail = if (Build.VERSION.SDK_INT >= 30) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, android.content.ComponentName(ctx, MediaSources.LISTENER_CLASS).flattenToString())
        } else null
        val fallback = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        runCatching { startActivity(detail ?: fallback) }.onFailure { runCatching { startActivity(fallback) } }
    }

    private fun imageRows(rows: SettingsRows, id: String, card: Card) {
        val ctx = rows.ctx
        val granted = RecentImages.hasAccess(ctx)
        rows.action(
            getString(R.string.feed_images_access),
            getString(if (granted) R.string.feed_images_access_granted else R.string.feed_images_access_missing),
        ) {
            if (RecentImages.hasAccess(ctx)) return@action
            requestPermission(RecentImages.permission) { ok ->
                if (!ok && !shouldShowRequestPermissionRationale(RecentImages.permission)) {
                    // Permanently denied: the system dialog no longer shows; send the user to app info.
                    runCatching {
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
                    }
                }
                rebuild()
            }
        }
        val counts = intArrayOf(5, 10, 15, 20)
        val count = card.int(Card.KEY_COUNT, Card.DEFAULT_IMAGE_COUNT)
        rows.action(getString(R.string.feed_images_count), count.toString()) {
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.feed_images_count)
                .setSingleChoiceItems(counts.map { it.toString() }.toTypedArray(), counts.indexOf(count)) { d, which ->
                    current(id)?.let { repo.update(it.with(Card.KEY_COUNT, counts[which])) }
                    d.dismiss()
                    rebuild()
                }
                .show()
        }
    }

    private fun placeRows(rows: SettingsRows, id: String, card: Card) {
        val places = card.places
        if (places.isEmpty()) rows.info(getString(R.string.feed_places_empty_settings))
        places.forEachIndexed { i, p ->
            val remove = rows.icon(R.drawable.feed_ic_close, getString(R.string.feed_remove)) {
                val c = current(id) ?: return@icon
                repo.update(c.withPlaces(c.places.filterIndexed { j, _ -> j != i }))
                rebuild()
            }
            rows.action(p.name, p.query.takeIf { it != p.name }, remove) { editPlace(id, i) }
        }
        rows.action(getString(R.string.feed_places_add), null) { editPlace(id, null) }
        rows.info(getString(R.string.feed_places_info))
    }

    private fun editPlace(id: String, index: Int?) {
        val card = current(id) ?: return
        val old = index?.let { card.places.getOrNull(it) }
        textDialog(
            getString(if (old == null) R.string.feed_places_add else R.string.feed_places_edit),
            listOf(
                Field(getString(R.string.feed_places_name), old?.name.orEmpty(), null),
                Field(getString(R.string.feed_places_address), old?.query.orEmpty(), null),
            ),
        ) { values ->
            val q = values[1].trim()
            if (q.isEmpty()) return@textDialog
            val place = Place(values[0].trim().ifEmpty { q }, q)
            val c = current(id) ?: return@textDialog
            val list = c.places.toMutableList()
            if (index != null && index in list.indices) list[index] = place else list += place
            repo.update(c.withPlaces(list))
            rebuild()
        }
    }

    private class Field(val hint: String, val value: String, val placeholder: String?)

    private fun textDialog(title: String, fields: List<Field>, onOk: (List<String>) -> Unit) {
        val ctx = requireContext()
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(20), ctx.dp(8), ctx.dp(20), 0)
        }
        val edits = fields.map { f ->
            val layout = TextInputLayout(ctx).apply {
                hint = f.hint
                f.placeholder?.let { placeholderText = it }
            }
            val edit = TextInputEditText(layout.context).apply {
                setText(f.value)
                isSingleLine = true
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            }
            layout.addView(edit)
            box.addView(layout, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = ctx.dp(8) })
            edit
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ -> onOk(edits.map { it.text?.toString().orEmpty() }) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ---- Summaries ----

    private fun dayNames(): List<String> {
        val symbols = java.text.DateFormatSymbols.getInstance()
        val short = symbols.shortWeekdays // index Calendar.SUNDAY(1)..SATURDAY(7)
        return (1..7).map { iso -> short[if (iso == 7) Calendar.SUNDAY else iso + 1].take(2) }
    }

    private fun rangeText(ctx: Context, r: TimeRange): String {
        val f = DateFormat.getTimeFormat(ctx)
        fun t(m: Int) = f.format(Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, m / 60); set(Calendar.MINUTE, m % 60)
        }.time)
        return if (r.isAllDay) getString(R.string.feed_schedule_all_day) else "${t(r.start)} – ${t(r.end)}"
    }

    private fun summary(ctx: Context, card: Card): String {
        val media = card.type == CardType.MEDIA
        val where = CardSurface.entries.filter { it in card.surfaces }.joinToString(", ") {
            getString(when (it) {
                CardSurface.FEED -> R.string.feed_where_feed
                CardSurface.DRAWER -> R.string.feed_where_drawer
                CardSurface.SEARCH -> R.string.feed_where_search
            })
        }.ifEmpty { getString(R.string.feed_where_nowhere) }
        val whenParts = buildList {
            if (media || card.conditions.requireMedia) add(getString(R.string.feed_when_media_short))
            card.conditions.schedule?.let { s ->
                val days = when (s.days) {
                    Schedule.ALL_DAYS -> getString(R.string.feed_every_day)
                    Schedule.WEEKDAYS -> getString(R.string.feed_weekdays)
                    setOf(6, 7) -> getString(R.string.feed_weekends)
                    else -> dayNames().filterIndexed { i, _ -> (i + 1) in s.days }.joinToString(" ")
                }
                add(if (s.ranges.isEmpty()) days else days + " " + s.ranges.joinToString(", ") { rangeText(ctx, it) })
            }
        }
        val w = whenParts.joinToString(" · ").ifEmpty { getString(R.string.feed_when_always) }
        return if (card.enabled) "$where · $w" else getString(R.string.feed_card_off)
    }

    companion object {
        const val ARG_CARD_ID = "card_id"
        const val ARG_ADD = "add"
        private const val STATE_EDITING = "editing"

        fun newInstance(cardId: String? = null, add: Boolean = false) = CardsSettingsFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_CARD_ID, cardId)
                putBoolean(ARG_ADD, add)
            }
        }
    }
}
