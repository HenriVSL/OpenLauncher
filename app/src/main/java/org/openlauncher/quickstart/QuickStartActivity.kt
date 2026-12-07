package org.openlauncher.quickstart

import android.content.Intent
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.google.android.material.radiobutton.MaterialRadioButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.data.set
import org.openlauncher.icons.IconPackInfo
import org.openlauncher.icons.IconPacks
import org.openlauncher.model.AppInfo
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.quickstart.importer.GridSize
import org.openlauncher.quickstart.importer.ImportResult
import org.openlauncher.quickstart.importer.ImportStats
import org.openlauncher.quickstart.importer.LauncherBackupReader
import org.openlauncher.quickstart.importer.LayoutImporter
import org.openlauncher.quickstart.importer.ParsedSource
import org.openlauncher.quickstart.importer.SourceKind
import org.openlauncher.theme.ThemeActivities
import org.openlauncher.settings.framework.Attr
import org.openlauncher.settings.framework.appearance
import org.openlauncher.settings.framework.copy
import org.openlauncher.settings.framework.dp
import org.openlauncher.settings.framework.themeColor

/**
 * Quick start: first-run setup, also reachable from Settings → Backup & restore. Steps: welcome,
 * default home app, home layout (import a backup file, copy the system dock apps, or keep the
 * default), notification badges, icon pack (only when one is installed), done.
 *
 * There is nothing to buy here: no paywall, subscription or upsell (DESIGN.md → Backup and restore).
 */
class QuickStartActivity : AppCompatActivity() {

    private enum class Step { WELCOME, DEFAULT_HOME, IMPORT, BADGES, ICON_PACK, DONE }

    /** Where the layout step is. */
    private sealed interface ImportState {
        data object Choose : ImportState
        data object Loading : ImportState
        data class Preview(val source: ParsedSource, val result: ImportResult, val icons: Map<Long, Drawable?>, val useSourceGrid: Boolean) : ImportState
        data class SystemDock(val apps: List<AppInfo>?) : ImportState
        data class Done(val summary: String) : ImportState
        data class Error(val message: Int) : ImportState
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val importer by lazy { LayoutImporter(this) }
    private lateinit var steps: List<Step>
    private var index = 0
    private var iconPacks: List<IconPackInfo> = emptyList()
    private var importState: ImportState = ImportState.Choose

    private lateinit var stepLabel: TextView
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var back: MaterialButton
    private lateinit var next: MaterialButton

    private val openDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(::readFile) }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeActivities.attach(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        iconPacks = IconPacks.installed(this)
        steps = Step.entries.filter { it != Step.ICON_PACK || iconPacks.isNotEmpty() }
        index = (savedInstanceState?.getInt(STATE_STEP) ?: 0).coerceIn(0, steps.size - 1)
        setContentView(buildFrame())
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBack()
        })
        render()
    }

    override fun onResume() {
        super.onResume()
        QuickStart.returnToTaskAfterRole = -1
        // Default-home and notification-access screens return here; show their new state.
        if (importState != ImportState.Loading) render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_STEP, index)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    // ---- frame ----

    private fun buildFrame(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(8), dp(8), 0)
        }
        stepLabel = TextView(this).apply {
            appearance(com.google.android.material.R.attr.textAppearanceLabelLarge)
            setTextColor(themeColor(Attr.primary))
        }
        top.addView(stepLabel, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        top.addView(textButton(R.string.quickstart_skip) { finishSetup() })
        root.addView(top, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(24))
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(12))
        }
        back = textButton(R.string.quickstart_back) { goBack() }
        next = MaterialButton(this).apply { setOnClickListener { goNext() } }
        bar.addView(back)
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(next)
        root.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            insets
        }
        return root
    }

    private val step get() = steps[index]

    private fun goNext() {
        if (index >= steps.size - 1) finishSetup() else { index++; render(scrollTop = true) }
    }

    private fun goBack() {
        when {
            step == Step.IMPORT && importState !is ImportState.Choose && importState != ImportState.Loading -> {
                importState = ImportState.Choose
                render()
            }
            index > 0 -> { index--; render(scrollTop = true) }
            else -> finishSetup()
        }
    }

    /** Leaving by any route counts as done: Quick start stays available in Settings. */
    private fun finishSetup() {
        QuickStart.markDone(this)
        HomeReset.check(this)
        finish()
    }

    private fun render(scrollTop: Boolean = false) {
        content.removeAllViews()
        stepLabel.text = getString(R.string.quickstart_step, index + 1, steps.size)
        back.visibility = if (index == 0) View.INVISIBLE else View.VISIBLE
        next.setText(
            when (step) {
                Step.WELCOME -> R.string.quickstart_get_started
                Step.DONE -> R.string.quickstart_finish
                else -> R.string.quickstart_next
            }
        )
        next.isEnabled = !(step == Step.IMPORT && importState == ImportState.Loading)
        when (step) {
            Step.WELCOME -> welcome()
            Step.DEFAULT_HOME -> defaultHome()
            Step.IMPORT -> layoutStep()
            Step.BADGES -> badges()
            Step.ICON_PACK -> iconPack()
            Step.DONE -> done()
        }
        if (scrollTop) scroll.scrollTo(0, 0)
    }

    // ---- steps ----

    private fun welcome() {
        title(R.string.quickstart_welcome_title)
        body(getString(R.string.quickstart_welcome_body))
    }

    private fun defaultHome() {
        title(R.string.quickstart_default_title)
        if (HomeReset.isDefault(this)) {
            status(getString(R.string.quickstart_default_done))
        } else {
            body(getString(R.string.quickstart_default_body))
            content.addView(filledButton(R.string.quickstart_set_default) { requestDefaultHome() }, buttonParams())
        }
    }

    /**
     * Granting the HOME role makes the role dialog start the new home activity (seen on a Ulefone
     * Android 16 build), which buries this wizard. Launcher.onResume brings this task back.
     */
    private fun requestDefaultHome() {
        QuickStart.returnToTaskAfterRole = taskId
        HomeReset.requestDefault(this)
    }

    private fun layoutStep() {
        title(R.string.quickstart_layout_title)
        when (val s = importState) {
            ImportState.Choose -> {
                body(getString(R.string.quickstart_layout_body))
                option(R.string.quickstart_import_file, R.string.quickstart_import_file_summary) { openDocument.launch(arrayOf("*/*")) }
                option(R.string.quickstart_import_system, R.string.quickstart_import_system_summary) {
                    importState = ImportState.SystemDock(null)
                    render()
                }
                option(R.string.quickstart_keep_default, R.string.quickstart_keep_default_summary) { goNext() }
            }
            ImportState.Loading -> {
                content.addView(CircularProgressIndicator(this).apply { isIndeterminate = true }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
                    gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(32)
                })
                body(getString(R.string.quickstart_import_reading)).gravity = Gravity.CENTER_HORIZONTAL
            }
            is ImportState.Preview -> preview(s)
            is ImportState.SystemDock -> systemDock(s)
            is ImportState.Done -> {
                status(s.summary)
                content.addView(textButton(R.string.quickstart_import_again) { importState = ImportState.Choose; render() }, buttonParams())
            }
            is ImportState.Error -> {
                body(getString(s.message))
                content.addView(filledButton(R.string.quickstart_import_try_again) { openDocument.launch(arrayOf("*/*")) }, buttonParams())
                content.addView(textButton(R.string.quickstart_back_to_choices) { importState = ImportState.Choose; render() }, buttonParams())
            }
        }
    }

    private fun readFile(uri: Uri) {
        importState = ImportState.Loading
        render()
        scope.launch {
            val apps = importer.awaitApps()
            val source = withContext(Dispatchers.IO) { LauncherBackupReader(this@QuickStartActivity).read(uri) }
            if (source is ParsedSource.Failure) {
                importState = ImportState.Error(source.message)
            } else {
                importState = buildPreview(source, apps, useSourceGrid = false) ?: ImportState.Error(R.string.quickstart_import_unsupported)
            }
            if (!isDestroyed) render()
        }
    }

    private suspend fun buildPreview(source: ParsedSource, apps: List<AppInfo>, useSourceGrid: Boolean): ImportState? = withContext(Dispatchers.IO) {
        var result = importer.plan(source, importer.target(), apps) ?: return@withContext null
        val sourceGrid = result.stats.sourceGrid
        if (useSourceGrid && sourceGrid != null && gridAllowed(sourceGrid)) {
            result = importer.plan(source, importer.target(sourceGrid), apps) ?: result
        }
        val items = result.plan.items
        val firstInFolder = items.filter { it.container > 0 }.groupBy { it.container }.mapValues { (_, l) -> l.minBy { it.cellX } }
        val icons = HashMap<Long, Drawable?>()
        for (i in items) {
            if (i.container != Container.DESKTOP && i.container != Container.DOCK) continue
            val shown = if (i.type == ItemType.FOLDER) firstInFolder[i.id] else i
            icons[i.id] = shown?.let { importer.previewIcon(it) }
        }
        ImportState.Preview(source, result, icons, useSourceGrid)
    }

    private fun gridAllowed(g: GridSize) = g.columns in 3..10 && g.rows in 3..12

    private fun preview(p: ImportState.Preview) {
        val st = p.result.stats
        val kind = (p.source as? ParsedSource.Favorites)?.kind
        body(getString(R.string.quickstart_preview_source, getString(sourceName(kind))))
        if (st.total == 0) {
            body(getString(R.string.quickstart_preview_nothing))
        } else {
            status(
                resources.getQuantityString(R.plurals.quickstart_preview_apps, st.apps, st.apps) + " · " +
                    resources.getQuantityString(R.plurals.quickstart_preview_folders, st.folders, st.folders) + " · " +
                    resources.getQuantityString(R.plurals.quickstart_preview_shortcuts, st.shortcuts, st.shortcuts),
            )
            body(
                resources.getQuantityString(R.plurals.quickstart_preview_pages, st.pages, st.pages) + " · " +
                    resources.getQuantityString(R.plurals.quickstart_preview_dock_items, st.dockItems, st.dockItems),
            )
            val target = importer.target(if (p.useSourceGrid) st.sourceGrid else null)
            content.addView(
                org.openlauncher.quickstart.LayoutThumbnails.build(this, p.result.plan.items, target.grid, target.dockSlots, p.icons),
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8); bottomMargin = dp(8) },
            )
        }
        notes(st).forEach { note(it) }
        val sg = st.sourceGrid
        val tg = importer.target().grid
        if (sg != null && sg != tg && gridAllowed(sg)) {
            content.addView(MaterialSwitch(this).apply {
                text = getString(R.string.quickstart_use_source_grid, sg.toString())
                isChecked = p.useSourceGrid
                setOnCheckedChangeListener { _, on ->
                    importState = ImportState.Loading
                    render()
                    scope.launch {
                        importState = buildPreview(p.source, importer.awaitApps(), on) ?: p
                        if (!isDestroyed) render()
                    }
                }
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(24), dp(8), dp(24), 0) })
        }
        if (st.total > 0) {
            note(getString(R.string.quickstart_preview_replaces))
            content.addView(filledButton(R.string.quickstart_apply) { applyImport(p) }, buttonParams())
        }
        content.addView(textButton(R.string.quickstart_choose_another) { openDocument.launch(arrayOf("*/*")) }, buttonParams())
    }

    private fun notes(st: ImportStats): List<String> {
        val r = resources
        val out = ArrayList<String>()
        if (st.widgetsDropped > 0) out += r.getQuantityString(R.plurals.quickstart_note_widgets, st.widgetsDropped, st.widgetsDropped)
        if (st.notInstalled > 0) out += r.getQuantityString(R.plurals.quickstart_note_not_installed, st.notInstalled, st.notInstalled)
        if (st.deepShortcutsDropped > 0) out += r.getQuantityString(R.plurals.quickstart_note_deep_shortcuts, st.deepShortcutsDropped, st.deepShortcutsDropped)
        if (st.otherDropped > 0) out += r.getQuantityString(R.plurals.quickstart_note_other, st.otherDropped, st.otherDropped)
        if (st.rescaled && st.sourceGrid != null && st.targetGrid != null) {
            out += getString(R.string.quickstart_note_rescaled, st.sourceGrid.toString(), st.targetGrid.toString())
        }
        if (st.moved > 0) out += r.getQuantityString(R.plurals.quickstart_note_moved, st.moved, st.moved)
        if (st.dockOverflow > 0) out += r.getQuantityString(R.plurals.quickstart_note_dock_overflow, st.dockOverflow, st.dockOverflow)
        return out
    }

    private fun sourceName(kind: SourceKind?) = when (kind) {
        SourceKind.NOVA -> R.string.quickstart_source_nova
        SourceKind.LAWNCHAIR -> R.string.quickstart_source_lawnchair
        SourceKind.LAUNCHER3 -> R.string.quickstart_source_launcher3
        null -> R.string.quickstart_source_openlauncher
        else -> R.string.quickstart_source_launcher3
    }

    private fun applyImport(p: ImportState.Preview) {
        importState = ImportState.Loading
        render()
        scope.launch {
            val plan = withContext(Dispatchers.IO) { importer.prepare(p.result) }
            val sg = p.result.stats.sourceGrid
            if (p.useSourceGrid && sg != null) {
                app.prefs.set(Prefs.HOME_COLUMNS, sg.columns)
                app.prefs.set(Prefs.HOME_ROWS, sg.rows)
            }
            importer.apply(plan)
            val apps = plan.items.count { it.type == ItemType.APP }
            val pages = plan.items.filter { it.container == Container.DESKTOP }.map { it.screen }.distinct().size
            importState = ImportState.Done(
                getString(
                    R.string.quickstart_import_done,
                    resources.getQuantityString(R.plurals.quickstart_preview_apps, apps, apps),
                    resources.getQuantityString(R.plurals.quickstart_preview_pages, pages, pages),
                )
            )
            if (!isDestroyed) render()
        }
    }

    private fun systemDock(s: ImportState.SystemDock) {
        body(getString(R.string.quickstart_system_explain))
        val apps = s.apps
        if (apps == null) {
            content.addView(filledButton(R.string.quickstart_copy_dock) {
                scope.launch {
                    val all = importer.awaitApps()
                    val slots = app.prefs[Prefs.DOCK_ICONS].coerceAtLeast(1)
                    val found = withContext(Dispatchers.IO) { SystemDock.resolve(this@QuickStartActivity, all, slots) }
                    importState = ImportState.SystemDock(found)
                    if (!isDestroyed) render()
                }
            }, buttonParams())
        } else if (apps.isEmpty()) {
            note(getString(R.string.quickstart_copy_dock_none))
        } else {
            body(getString(R.string.quickstart_copy_dock_found))
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(24), dp(4), dp(24), dp(4))
            }
            for (a in apps) {
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                }
                cell.addView(ImageView(this).apply { setImageDrawable(app.icons.get(a.key).copy()) }, LinearLayout.LayoutParams(dp(44), dp(44)))
                cell.addView(TextView(this).apply {
                    text = a.label
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    appearance(com.google.android.material.R.attr.textAppearanceLabelSmall)
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                row.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
            content.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            content.addView(filledButton(R.string.quickstart_copy_dock_apply) {
                SystemDock.apply(this, apps)
                importState = ImportState.Done(getString(R.string.quickstart_copy_dock_done, apps.size))
                render()
            }, buttonParams())
        }
        content.addView(textButton(R.string.quickstart_back_to_choices) { importState = ImportState.Choose; render() }, buttonParams())
    }

    private fun badges() {
        title(R.string.quickstart_badges_title)
        body(getString(R.string.quickstart_badges_body))
        val enabled = app.prefs[Prefs.BADGES_ENABLED]
        val access = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        when {
            enabled && access -> status(getString(R.string.quickstart_badges_on))
            enabled -> {
                note(getString(R.string.quickstart_badges_waiting))
                content.addView(filledButton(R.string.quickstart_badges_open_access) { openListenerSettings() }, buttonParams())
                content.addView(textButton(R.string.quickstart_badges_turn_off) { app.prefs.set(Prefs.BADGES_ENABLED, false); render() }, buttonParams())
            }
            else -> content.addView(filledButton(R.string.quickstart_badges_enable) {
                app.prefs.set(Prefs.BADGES_ENABLED, true)
                if (access) render() else openListenerSettings()
            }, buttonParams())
        }
    }

    /** OpenLauncher's own access page where the system has one, so the user needn't find us in a list. */
    private fun openListenerSettings() {
        org.openlauncher.notifications.NotificationAccess.openSettings(this)
    }

    private fun iconPack() {
        title(R.string.quickstart_icon_pack_title)
        body(getString(R.string.quickstart_icon_pack_body))
        val current = app.prefs[Prefs.ICON_PACK]
        val group = RadioGroup(this).apply { setPadding(dp(24), 0, dp(24), 0) }
        val choices = listOf("" to getString(R.string.quickstart_icon_pack_system)) + iconPacks.map { it.packageName to it.label }
        choices.forEach { (pkg, label) ->
            group.addView(MaterialRadioButton(this).apply {
                id = View.generateViewId()
                text = label
                isChecked = pkg == current
                minHeight = dp(48)
                setOnCheckedChangeListener { _, checked -> if (checked) app.prefs.set(Prefs.ICON_PACK, pkg) }
                if (pkg.isNotEmpty()) {
                    val icon = runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull()
                    icon?.setBounds(0, 0, dp(32), dp(32))
                    setCompoundDrawablesRelative(null, null, icon, null)
                }
            }, RadioGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        content.addView(group, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun done() {
        title(R.string.quickstart_done_title)
        body(getString(R.string.quickstart_done_body))
        if (!HomeReset.isDefault(this)) {
            note(getString(R.string.quickstart_done_not_default))
            content.addView(textButton(R.string.quickstart_set_default) { requestDefaultHome() }, buttonParams())
        }
    }

    // ---- view helpers ----

    private fun title(res: Int) = content.addView(TextView(this).apply {
        setText(res)
        appearance(com.google.android.material.R.attr.textAppearanceHeadlineMedium)
        setPadding(dp(24), dp(16), dp(24), dp(8))
    }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    private fun body(text: CharSequence): TextView = TextView(this).apply {
        this.text = text
        appearance(com.google.android.material.R.attr.textAppearanceBodyLarge)
        setTextColor(themeColor(Attr.onSurfaceVariant))
        setPadding(dp(24), dp(4), dp(24), dp(8))
    }.also { content.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }

    private fun status(text: CharSequence) = content.addView(TextView(this).apply {
        this.text = text
        appearance(com.google.android.material.R.attr.textAppearanceTitleMedium)
        setPadding(dp(24), dp(8), dp(24), dp(8))
    }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    private fun note(text: CharSequence) = content.addView(TextView(this).apply {
        this.text = getString(R.string.quickstart_bullet, text)
        appearance(Attr.summaryText)
        setTextColor(themeColor(Attr.onSurfaceVariant))
        setPadding(dp(24), dp(2), dp(24), dp(2))
    }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    private fun option(title: Int, summary: Int, onClick: () -> Unit) {
        val card = MaterialCardView(this, null, com.google.android.material.R.attr.materialCardViewOutlinedStyle).apply {
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        box.addView(TextView(this).apply { setText(title); appearance(com.google.android.material.R.attr.textAppearanceTitleMedium) })
        box.addView(TextView(this).apply {
            setText(summary)
            appearance(Attr.summaryText)
            setTextColor(themeColor(Attr.onSurfaceVariant))
            setPadding(0, dp(4), 0, 0)
        })
        card.addView(box)
        content.addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(dp(16), dp(6), dp(16), dp(6)) })
    }

    private fun filledButton(text: Int, onClick: () -> Unit) = MaterialButton(this).apply {
        setText(text)
        setOnClickListener { onClick() }
    }

    private fun textButton(text: Int, onClick: () -> Unit) =
        MaterialButton(this, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            setText(text)
            setOnClickListener { onClick() }
        }

    private fun buttonParams() = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
        marginStart = dp(24); topMargin = dp(4)
    }

    companion object {
        const val EXTRA_FIRST_RUN = "org.openlauncher.extra.QUICKSTART_FIRST_RUN"
        private const val STATE_STEP = "step"
    }
}
