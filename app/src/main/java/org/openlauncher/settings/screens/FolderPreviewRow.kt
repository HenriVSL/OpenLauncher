package org.openlauncher.settings.screens

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.openlauncher.R
import org.openlauncher.app
import org.openlauncher.data.FolderMode
import org.openlauncher.data.Prefs
import org.openlauncher.data.ScrollDirection
import org.openlauncher.data.get
import org.openlauncher.folder.FolderMath
import org.openlauncher.settings.StyleSurface
import org.openlauncher.settings.framework.GridPreviewView
import org.openlauncher.settings.framework.Row
import org.openlauncher.settings.framework.copy
import org.openlauncher.settings.framework.dp
import org.openlauncher.theme.LauncherTheme
import org.openlauncher.theme.SystemBarLogic
import org.openlauncher.ui.IconView

/**
 * Settings → Folders live preview (DESIGN.md → Folders → Window settings): a small open folder
 * named "Folder" with four installed apps over the wallpaper, drawn like the real folder window.
 * Follows icon size (live while dragging), labels, Style → Folders colours, mode, corner radius,
 * shadow, Show folder name and the grid columns.
 */
class FolderPreviewRow : Row() {
    private lateinit var frame: FrameLayout
    private val icons = ArrayList<IconView>()
    private var live: Int? = null

    override fun create(): View {
        frame = FrameLayout(ctx).apply {
            background = GridPreviewView.loadWallpaper(ctx, allowImage = false)
            (background as? GradientDrawable)?.cornerRadius = dp(16).toFloat()
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            minimumHeight = dp(160)
        }
        return LinearLayout(ctx).apply {
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(frame, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    /** Called by the icon-size slider while dragging. */
    fun setLive(percent: Int) {
        live = percent
        icons.forEach {
            it.iconScalePercent = percent
            it.layoutParams = it.layoutParams.apply { width = cellWidth(percent) }
        }
    }

    override fun onBind() {
        live = null
        build()
    }

    private fun dp(v: Int): Int = ctx.dp(v)

    /** Same cell width as the folder window: the icon plus room for its label. */
    private fun cellWidth(percent: Int): Int = dp(48 * percent / 100 + 28)

    private fun iconPercent(): Int = live ?: prefs[Prefs.FOLDER_ICON_SIZE].takeIf { it > 0 } ?: prefs[Prefs.HOME_ICON_SIZE]

    /** Rebuilt on every bind (any setting change); four icons are cheap. */
    private fun build() {
        frame.removeAllViews()
        icons.clear()
        // refresh(): the pref that triggered this bind may not have reached the engine's listener yet.
        val c = LauncherTheme.get(ctx).refresh().colors(StyleSurface.FOLDER)
        val immersive = prefs[Prefs.FOLDER_MODE] == FolderMode.IMMERSIVE
        val showName = prefs[Prefs.FOLDER_SHOW_NAME]
        val labels = prefs[Prefs.FOLDER_LABELS]
        val apps = ctx.app.apps.apps.value.take(4)

        val card = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val name = TextView(ctx).apply {
            setText(R.string.folder_unnamed)
            setTextColor(c.text)
            textSize = if (immersive) 20f else 15f
            gravity = if (immersive) Gravity.CENTER else Gravity.START or Gravity.CENTER_VERTICAL
            maxLines = 1
        }
        val more = ImageView(ctx).apply {
            setImageResource(R.drawable.folder_ic_more)
            imageTintList = ColorStateList.valueOf(c.secondaryText)
            scaleType = ImageView.ScaleType.CENTER
        }

        val grid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        if (apps.isEmpty()) {
            grid.addView(TextView(ctx).apply { setText(R.string.settings_preview_empty); setTextColor(c.secondaryText) })
        } else {
            val paged = prefs[Prefs.FOLDER_SCROLL] == ScrollDirection.HORIZONTAL
            val cols = FolderMath.grid(apps.size, prefs[Prefs.FOLDER_GRID_COLUMNS], prefs[Prefs.FOLDER_GRID_ROWS], 4, 4, paged).columns
            apps.chunked(cols.coerceAtLeast(1)).forEach { rowApps ->
                val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                rowApps.forEach { a ->
                    val v = IconView(ctx).apply {
                        useSurfaceStyle(c.text)
                        iconScalePercent = iconPercent()
                        showLabel = labels
                        isClickable = false
                        isLongClickable = false
                        setPadding(0, dp(6), 0, 0)
                        bind(ctx.app.icons.get(a.key).copy(), ctx.app.icons.labelFor(a))
                    }
                    icons += v
                    row.addView(v, LinearLayout.LayoutParams(cellWidth(iconPercent()), WRAP_CONTENT))
                }
                grid.addView(row)
            }
        }

        if (immersive) {
            // Full-screen panel: folder scrim edge to edge, title above the contents.
            card.setBackgroundColor(SystemBarLogic.folderScrim(c))
            card.setPadding(dp(16), dp(12), dp(16), dp(16))
            val header = FrameLayout(ctx)
            if (showName) header.addView(name, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
            header.addView(more, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.END or Gravity.CENTER_VERTICAL))
            card.addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            card.addView(grid, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(8) })
            frame.addView(card, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        } else {
            card.background = GradientDrawable().apply {
                setColor(c.background)
                cornerRadius = dp(prefs[Prefs.FOLDER_RADIUS]).toFloat()
            }
            card.elevation = if (prefs[Prefs.FOLDER_SHADOW]) dp(8).toFloat() else 0f
            card.clipToOutline = true
            card.setPadding(dp(12), dp(12), dp(12), dp(4))
            card.addView(grid, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL })
            // Footer as in the window: the name (if shown) and ⋮ at the end.
            val footer = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }
            if (showName) footer.addView(name, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(4) })
            footer.addView(more, LinearLayout.LayoutParams(dp(36), dp(36)))
            card.addView(footer, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            frame.addView(card, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER).apply {
                setMargins(dp(24), dp(24), dp(24), dp(24))
            })
        }
    }
}
