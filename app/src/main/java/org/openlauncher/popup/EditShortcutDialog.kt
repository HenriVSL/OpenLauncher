package org.openlauncher.popup

import android.app.Activity
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.drawer.DrawerGroup
import org.openlauncher.drawer.DrawerGroupStore
import org.openlauncher.actions.ActionPickerActivity
import org.openlauncher.app
import org.openlauncher.folder.FolderIcons
import org.openlauncher.icons.IconCache
import org.openlauncher.icons.IconPacks
import org.openlauncher.icons.IconPicker
import org.openlauncher.model.AppInfo
import org.openlauncher.model.AppKey
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem
import org.openlauncher.theme.ThemeContexts

/**
 * The Edit shortcut dialog: icon (tap to pick), label, per-icon Swipe up / Swipe down actions, and
 * for folders Swipe to open folder. For drawer apps (no layout item) it edits the per-app icon and
 * label overrides instead and shows the drawer-groups checklist.
 */
class EditShortcutDialog(private val launcher: Launcher) {
    /** Dialog content follows Style → Palette/Mode like the Material dialog around it. */
    private val ui = ThemeContexts.wrap(launcher)
    private val style = PopupStyle(launcher, ThemeContexts.dialogColors(launcher))
    private val app get() = launcher.app

    // Edited state
    private var customIcon: String? = null
    private var swipeUp: String? = null
    private var swipeDown: String? = null
    private var swipeToOpen = false

    private lateinit var preview: ImageView
    private lateinit var caption: TextView

    fun showForItem(original: LayoutItem) {
        val item = app.layout.get(original.id) ?: original
        val isFolder = item.type == ItemType.FOLDER
        captionIsFolder = isFolder
        customIcon = item.customIcon
        swipeUp = item.swipeUpAction
        swipeDown = item.swipeDownAction
        swipeToOpen = item.swipeToOpen
        val defaultLabel = when {
            isFolder -> ""
            item.type == ItemType.APP -> item.appKey?.let { app.apps.find(it)?.label }.orEmpty()
            else -> ""
        }
        val content = column()
        content.addView(iconSection(item.appKey) { ref -> previewFor(item, ref) })
        val label = labelField(content, if (isFolder) R.string.popup_edit_name else R.string.popup_edit_label, item.title ?: defaultLabel)
        if (isFolder) content.addView(swipeToOpenSwitch())
        content.addView(actionRow(R.string.popup_edit_swipe_up, { swipeUp }) { swipeUp = it })
        content.addView(actionRow(R.string.popup_edit_swipe_down, { swipeDown }) { swipeDown = it })
        refreshPreview { ref -> previewFor(item, ref) }

        dialog(if (isFolder) R.string.popup_edit_folder_title else R.string.popup_edit_title, content) {
            val text = label.text?.toString().orEmpty()
            val title = when {
                isFolder -> text.trim().ifEmpty { null }
                item.title == null && text == defaultLabel -> null // keep following the app's label
                else -> text // "" hides the label for this icon only
            }
            val latest = app.layout.get(item.id) ?: return@dialog
            app.layout.update(
                latest.copy(
                    title = title, customIcon = customIcon,
                    swipeUpAction = swipeUp, swipeDownAction = swipeDown, swipeToOpen = swipeToOpen,
                ),
            )
        }
    }

    fun showForApp(info: AppInfo) {
        val overrides = app.icons.overrides
        customIcon = overrides.icon(info.key)
        val content = column()
        content.addView(iconSection(info.key) { ref -> ref?.let { app.icons.resolveRef(it) } ?: baseIcon(info.key) })
        val label = labelField(content, R.string.popup_edit_label, overrides.label(info.key) ?: info.label)
        val groups = groupsChecklist(content, info.key)
        refreshPreview { ref -> ref?.let { app.icons.resolveRef(it) } ?: baseIcon(info.key) }
        dialog(R.string.popup_edit_title, content) {
            val text = label.text?.toString().orEmpty()
            overrides.set(info.key, customIcon, if (text == info.label) null else text)
            app.icons.invalidate(info.packageName)
            groups.apply()
        }
    }

    // ---- sections ----

    private fun column() = LinearLayout(ui).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(style.dp(24), style.dp(12), style.dp(24), 0)
    }

    private fun iconSection(key: AppKey?, source: (String?) -> Drawable?): View {
        val box = LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, style.dp(12))
        }
        preview = ImageView(ui).apply {
            background = style.ripple(style.dpf(36f))
            contentDescription = launcher.getString(R.string.popup_edit_icon)
            setOnClickListener {
                IconPicker(launcher, key) { ref ->
                    customIcon = ref
                    refreshPreview(source)
                }.show()
            }
        }
        box.addView(preview, LinearLayout.LayoutParams(style.dp(72), style.dp(72)))
        caption = TextView(ui).apply {
            setTextColor(style.onSurfaceVariant)
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, style.dp(6), 0, 0)
        }
        box.addView(caption, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        captionKey = key
        return box
    }

    private var captionKey: AppKey? = null
    private var captionIsFolder = false

    private fun refreshPreview(source: (String?) -> Drawable?) {
        preview.setImageDrawable(source(customIcon))
        caption.text = describeSource(customIcon)
    }

    private fun previewFor(item: LayoutItem, ref: String?): Drawable? {
        if (ref != null) app.icons.resolveRef(ref)?.let { return it }
        if (item.type == ItemType.FOLDER) return FolderIcons.previewDrawable(launcher, item.id)
        return app.icons.getForItem(item.copy(customIcon = null))
    }

    private fun baseIcon(key: AppKey): Drawable? = app.icons.resolveRef(IconCache.APP + key.flatten())

    /** Caption under the preview: where the current icon comes from. */
    private fun describeSource(ref: String?): String = when {
        ref == null && captionIsFolder -> launcher.getString(R.string.popup_icon_source_folder)
        ref == null -> launcher.getString(if (isAdaptive(captionKey)) R.string.popup_icon_source_adaptive else R.string.popup_icon_source_legacy)
        ref.startsWith(IconCache.PACK) -> {
            val pkg = ref.removePrefix(IconCache.PACK).substringBefore('/')
            val label = IconPacks.installed(launcher).firstOrNull { it.packageName == pkg }?.label ?: pkg
            launcher.getString(R.string.popup_icon_source_pack, label)
        }
        ref.startsWith(org.openlauncher.icons.builtin.BuiltInIcons.SCHEME) -> launcher.getString(R.string.builtin_icon_source)
        ref.startsWith(IconCache.APP) -> {
            val label = AppKey.unflatten(ref.removePrefix(IconCache.APP))?.let { app.apps.find(it)?.label } ?: "?"
            launcher.getString(R.string.popup_icon_source_app, label)
        }
        else -> launcher.getString(R.string.popup_icon_source_gallery)
    }

    private fun isAdaptive(key: AppKey?): Boolean {
        key ?: return false
        val user = app.apps.userFor(key.userSerial) ?: return false
        val la = launcher.getSystemService(LauncherApps::class.java)
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(key.component)
        val icon = runCatching { la.resolveActivity(intent, user)?.getIcon(0) }.getOrNull()
        return icon is AdaptiveIconDrawable
    }

    private fun labelField(parent: LinearLayout, hintRes: Int, value: String): TextInputEditText {
        val layout = TextInputLayout(ui).apply {
            hint = launcher.getString(hintRes)
            helperText = launcher.getString(R.string.popup_edit_label_hint)
        }
        val edit = TextInputEditText(layout.context).apply {
            setText(value)
            isSingleLine = true
        }
        layout.addView(edit, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        parent.addView(layout, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return edit
    }

    private fun swipeToOpenSwitch(): View {
        val row = twoLine(R.string.popup_edit_swipe_to_open, launcher.getString(R.string.popup_edit_swipe_to_open_summary))
        val sw = MaterialSwitch(ui).apply { isChecked = swipeToOpen; setOnCheckedChangeListener { _, c -> swipeToOpen = c } }
        row.first.addView(sw)
        row.first.setOnClickListener { sw.toggle() }
        return row.first
    }

    private fun actionRow(titleRes: Int, get: () -> String?, set: (String?) -> Unit): View {
        val (row, summary) = twoLine(titleRes, ActionLabels.describe(launcher, get()))
        row.setOnClickListener {
            val intent = Intent(launcher, ActionPickerActivity::class.java)
                .putExtra(ActionPickerActivity.EXTRA_TITLE, launcher.getString(titleRes))
            launcher.startForResult(intent) { code, data ->
                if (code != Activity.RESULT_OK || data == null) return@startForResult
                val value = data.getStringExtra(ActionPickerActivity.EXTRA_VALUE)?.takeIf { it.isNotEmpty() && it != "none" }
                set(value)
                summary.text = data.getStringExtra(ActionPickerActivity.EXTRA_LABEL) ?: ActionLabels.describe(launcher, value)
            }
        }
        return row
    }

    /** A settings-style row: title + summary, with room on the right for a control. */
    private fun twoLine(titleRes: Int, summaryText: String): Pair<LinearLayout, TextView> {
        val row = LinearLayout(ui).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = style.dp(64)
            background = style.ripple(style.dpf(12f))
            isClickable = true
        }
        val texts = LinearLayout(ui).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(ui).apply { setText(titleRes); setTextColor(style.onSurface); textSize = 16f })
        val summary = TextView(ui).apply { text = summaryText; setTextColor(style.onSurfaceVariant); textSize = 14f }
        texts.addView(summary)
        row.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        return row to summary
    }

    /** Pending drawer-group membership edits from the checklist; [apply] writes them on Save. */
    private class GroupEdits(val apply: () -> Unit)

    /**
     * Drawer Edit dialog: a checklist of the drawer groups (tabs and folders) the app belongs to,
     * plus New group to add one containing it (created when the dialog is saved).
     */
    private fun groupsChecklist(content: LinearLayout, key: AppKey): GroupEdits {
        val store = DrawerGroupStore.get(launcher)
        val member = key.flatten()
        val wanted = HashMap<String, Boolean>()
        val pendingGroups = ArrayList<DrawerGroup>()
        content.addView(TextView(ui).apply {
            setText(R.string.popup_edit_groups)
            setTextColor(style.onSurface)
            textSize = 16f
            setPadding(0, style.dp(12), 0, style.dp(4))
        })
        val list = LinearLayout(ui).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list)
        fun addRow(g: DrawerGroup, checked: Boolean) {
            val kind = launcher.getString(if (g.kind == DrawerGroup.Kind.TAB) R.string.popup_group_tab else R.string.popup_group_folder)
            list.addView(com.google.android.material.checkbox.MaterialCheckBox(ui).apply {
                text = "${g.name} · $kind"
                setTextColor(style.onSurface)
                isChecked = checked
                setOnCheckedChangeListener { _, c -> wanted[g.id] = c }
            })
        }
        for (g in store.groups.value) addRow(g, member in g.members)
        content.addView(com.google.android.material.button.MaterialButton(
            launcher, null, androidx.appcompat.R.attr.borderlessButtonStyle,
        ).apply {
            setText(R.string.popup_new_group)
            setOnClickListener {
                val field = android.widget.EditText(ui).apply { setSingleLine(); setHint(R.string.popup_group_name) }
                MaterialAlertDialogBuilder(ui)
                    .setTitle(R.string.popup_new_group)
                    .setView(android.widget.FrameLayout(ui).apply {
                        setPadding(style.dp(24), style.dp(8), style.dp(24), 0)
                        addView(field)
                    })
                    .setPositiveButton(R.string.popup_save) { _, _ ->
                        val name = field.text?.toString()?.trim().orEmpty()
                        // Created on the Edit dialog's Save, so Cancel leaves no empty group behind.
                        if (name.isNotEmpty()) {
                            val g = DrawerGroup("new:${pendingGroups.size}", name, DrawerGroup.Kind.FOLDER, emptyList())
                            pendingGroups += g
                            wanted[g.id] = true
                            addRow(g, true)
                        }
                    }
                    .setNegativeButton(R.string.popup_cancel, null)
                    .show()
            }
        })
        return GroupEdits {
            val pending = pendingGroups.associateBy { it.id }
            wanted.forEach { (id, c) ->
                val p = pending[id]
                if (p == null) store.setMembership(key, id, c) else if (c) store.create(p.name, p.kind, listOf(member))
            }
        }
    }

    private fun dialog(titleRes: Int, content: LinearLayout, onSave: () -> Unit) {
        MaterialAlertDialogBuilder(ui)
            .setTitle(titleRes)
            .setView(ScrollView(ui).apply { addView(content) })
            .setPositiveButton(R.string.popup_save) { _, _ -> onSave() }
            .setNegativeButton(R.string.popup_cancel, null)
            .show()
    }
}
