package org.openlauncher.folder

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.openlauncher.Launcher
import org.openlauncher.app
import org.openlauncher.data.FolderIconLayout
import org.openlauncher.data.IconShape
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.icons.IconShapes
import org.openlauncher.icons.IconsExtraPrefs
import org.openlauncher.model.Container
import org.openlauncher.notifications.BadgeBinder
import org.openlauncher.model.LayoutItem
import org.openlauncher.theme.LauncherTheme
import org.openlauncher.theme.ThemeSurface
import org.openlauncher.theme.ThemeViews
import org.openlauncher.ui.IconView

/**
 * Badge roll-up hook for folder icons: the badges package sets [countFor] (sum of the contents'
 * notification counts) and bumps [version] when counts change.
 */
object FolderBadges {
    var countFor: ((folder: LayoutItem, contents: List<LayoutItem>) -> Int)? = null
    val version = MutableStateFlow(0)
}

/** Folder appearance settings (Settings → Folders → Folder icon appearance), read once per render. */
data class FolderIconStyle(
    val layout: FolderIconLayout,
    val shape: IconShape,
    val customRadiusPct: Int,
    val clip: Boolean,
    val outline: Boolean,
    val background: Int,
    val outlineColor: Int,
) {
    /** Background with square-ish corners, where preview icons may spread further out. */
    val isSquare: Boolean get() = when (shape) {
        IconShape.ROUNDED_SQUARE, IconShape.SQUIRCLE, IconShape.SQUARE, IconShape.PEBBLE -> true
        IconShape.CUSTOM -> customRadiusPct < 60
        else -> false
    }

    companion object {
        fun from(context: Context): FolderIconStyle {
            val p = context.app.prefs
            var shape = p[Prefs.FOLDER_ICON_SHAPE]
            if (shape == IconShape.ADAPTIVE) shape = p[Prefs.ICON_SHAPE]
            if (shape == IconShape.ADAPTIVE) shape = IconShape.ROUND
            val bg = if (p[Prefs.FOLDER_MATCH_WINDOW]) FolderStyle.windowColor(context) else 0x73FFFFFF
            return FolderIconStyle(
                p[Prefs.FOLDER_ICON_LAYOUT], shape, p[IconsExtraPrefs.CUSTOM_RADIUS],
                p[Prefs.FOLDER_CLIP], p[Prefs.FOLDER_OUTLINE], bg, 0xD9FFFFFF.toInt(),
            )
        }
    }
}

object FolderStyle {
    /** Folder window colour: Style → Folders surface with its transparency (theming engine). */
    fun windowColor(context: Context): Int = LauncherTheme.get(context).colors(ThemeSurface.FOLDER).background
}

/**
 * Folder icon: up to four content icons arranged per [FolderIconStyle.layout] on a background
 * shape. Inset like rendered app icons so folders line up with neighbouring apps.
 */
class FolderPreviewDrawable(private val icons: List<Drawable>, private val fs: FolderIconStyle) : Drawable() {
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fs.background }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE; color = fs.outlineColor }
    private var path = Path()
    private var pathSize = -1

    override fun draw(canvas: Canvas) {
        val b = bounds
        val side = minOf(b.width(), b.height())
        if (side <= 0) return
        val inset = side * 0.04f
        val s = side - 2 * inset
        if (pathSize != side) {
            path = IconShapes.path(fs.shape, s, fs.customRadiusPct)
            pathSize = side
        }
        canvas.save()
        canvas.translate(b.left + (b.width() - side) / 2f + inset, b.top + (b.height() - side) / 2f + inset)
        canvas.drawPath(path, bgPaint)
        if (fs.clip) canvas.clipPath(path)
        val slots = FolderMath.previewSlots(fs.layout, icons.size, fs.isSquare)
        for (i in FolderMath.drawOrder(fs.layout, icons.size)) {
            val slot = slots.getOrNull(i) ?: continue
            val d = icons[i]
            val size = slot.size * s
            val l = (slot.cx * s - size / 2).toInt()
            val t = (slot.cy * s - size / 2).toInt()
            d.setBounds(l, t, l + size.toInt(), t + size.toInt())
            if (slot.rotation != 0f) {
                canvas.save()
                canvas.rotate(slot.rotation, slot.cx * s, slot.cy * s + size)
                d.draw(canvas)
                canvas.restore()
            } else d.draw(canvas)
        }
        canvas.restore()
        if (fs.outline) {
            outlinePaint.strokeWidth = side * 0.025f
            canvas.save()
            canvas.translate(b.left + (b.width() - side) / 2f + inset, b.top + (b.height() - side) / 2f + inset)
            canvas.drawPath(path, outlinePaint)
            canvas.restore()
        }
    }

    override fun getIntrinsicWidth() = -1
    override fun getIntrinsicHeight() = -1
    override fun setAlpha(alpha: Int) { bgPaint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

object FolderIcons {

    /**
     * A folder icon built from [icons] (the first [FolderMath.MAX_PREVIEW] are used) with the
     * current Folder icon appearance settings. For folders that are not layout items, such as
     * drawer folders.
     */
    /**
     * [plate] replaces the default translucent white background (made for wallpapers) when the icon
     * sits on an opaque surface such as the drawer or the search window, unless the background
     * follows the folder window colour.
     */
    fun drawableFor(context: Context, icons: List<Drawable>, plate: Int? = null): Drawable =
        FolderPreviewDrawable(icons.take(FolderMath.MAX_PREVIEW), styleOn(context, plate))

    private fun styleOn(context: Context, plate: Int?): FolderIconStyle {
        val st = FolderIconStyle.from(context)
        return if (plate == null || context.app.prefs[Prefs.FOLDER_MATCH_WINDOW]) st else st.copy(background = plate)
    }

    /** The folder's icon drawable: its custom icon if set, else the content preview. */
    fun previewDrawable(launcher: Launcher, folderId: Long, plate: Int? = null): Drawable {
        val app = launcher.app
        val folder = app.layout.get(folderId)
        folder?.customIcon?.let { ref -> app.icons.resolveRef(ref)?.let { return it } }
        val contents = app.layout.folderContents(folderId)
        val icons = contents.take(FolderMath.MAX_PREVIEW).map { app.icons.getForItem(it) }
        return FolderPreviewDrawable(icons, styleOn(launcher, plate))
    }

    /** Everything that changes how a folder icon looks; used to skip redundant rebinds. */
    private data class Snapshot(val folder: LayoutItem?, val contents: List<LayoutItem>)

    /**
     * The folder icon view for the desktop/dock. Watches the layout while attached and rebinds
     * whenever the folder or its contents change. Tap opens (or launches the first app with Swipe to
     * open folder on); long-press shows the folder popup. Home may replace both listeners.
     */
    fun createIconView(launcher: Launcher, folder: LayoutItem): IconView {
        val app = launcher.app
        val v = IconView(launcher)
        ThemeViews.desktopLabel(v, LauncherTheme.get(launcher).colors(ThemeSurface.HOME))
        val p = app.prefs
        val inDock = folder.container == Container.DOCK
        val homeSize = p[Prefs.HOME_ICON_SIZE]
        v.iconScalePercent = if (inDock) p[Prefs.DOCK_ICON_SIZE].takeIf { it > 0 } ?: homeSize else homeSize
        v.tag = folder

        fun bind(item: LayoutItem) {
            v.tag = item
            v.showLabel = (if (inDock) p[Prefs.DOCK_LABELS] else p[Prefs.HOME_LABELS]) && item.title != ""
            v.bind(previewDrawable(launcher, item.id), item.title.orEmpty())
            // Follows Settings → Notification badges style/size (roll-up of the contents).
            // Size 0: sized from IconView's badge slot, which follows icon-size changes made after bind.
            v.badge = BadgeBinder.badgeForFolder(launcher, app.layout.folderContents(item.id), 0)
        }
        bind(folder)

        v.setOnClickListener {
            val current = it.tag as? LayoutItem ?: return@setOnClickListener
            if (current.swipeToOpen) {
                app.layout.folderContents(current.id).firstOrNull()?.let { first -> FolderActions.launchItem(launcher, first, it); return@setOnClickListener }
            }
            launcher.folders.open(current, it)
        }
        v.setOnLongClickListener {
            val current = it.tag as? LayoutItem ?: return@setOnLongClickListener false
            launcher.popup.showForFolder(current, it)
            true
        }

        v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            var job: Job? = null
            override fun onViewAttachedToWindow(view: View) {
                val id = (v.tag as LayoutItem).id
                job = CoroutineScope(Dispatchers.Main).launch {
                    val snapshots: StateFlow<List<LayoutItem>> = app.layout.items
                    combine(
                        snapshots.map { list -> Snapshot(list.firstOrNull { it.id == id }, list.filter { it.container == id }.sortedBy { it.cellX }) }
                            .distinctUntilChanged(),
                        app.icons.version,
                        FolderBadges.version,
                    ) { snap, _, _ -> snap }.collect { snap -> snap.folder?.let { bind(it) } }
                }
            }
            override fun onViewDetachedFromWindow(view: View) {
                job?.cancel(); job = null
            }
        })
        return v
    }
}
