package org.openlauncher.home

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import org.openlauncher.DragPayload
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.Surface
import org.openlauncher.actions.ActionPickerActivity
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.model.AppKey
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem
import org.openlauncher.util.AppActions
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Drag and drop onto the home screen. Tracks the finger through [Launcher.touchInterceptor]
 * (so drags started in the drawer, a popup, a folder or the widget sheet keep working), draws
 * the drag visual in the overlay layer, previews the drop cell and applies the drop.
 */
class DragManager(private val launcher: Launcher, private val ctrl: HomeControllerImpl) {

    var isDragging = false
        private set

    private val home get() = ctrl.home
    private val layout get() = launcher.app.layout
    private val prefs get() = launcher.app.prefs
    private val dp = launcher.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(launcher).scaledTouchSlop

    private class Pending(val item: LayoutItem, val view: View, val x: Float, val y: Float, val surface: Surface)
    private var pending: Pending? = null

    private var payload: DragPayload? = null
    private var source = Surface.DESKTOP
    private var dragView: ImageView? = null
    private var originalView: View? = null
    private var offsetX = 0f
    private var offsetY = 0f
    private var spanX = 1
    private var spanY = 1
    /** Can join or form a folder. */
    private var mergeable = true
    /** Fits a dock slot. */
    private var iconSized = true
    private var draggedId = 0L
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var previewOn: CellLayout? = null
    private var dropBar: DropTargetBar? = null
    private var pagesAdded = 0

    private sealed class Target {
        data class Grid(val container: Long, val screen: Int, val cell: CellLayout, val decision: DropDecision) : Target()
        data class Bar(val t: DropTargetBar.Target) : Target()
    }

    // ---- Starting ----

    /** Called on long-press of a home item: the popup is showing; moving past slop starts a drag. */
    fun beginPending(item: LayoutItem, view: View, rawX: Float, rawY: Float, surface: Surface) {
        if (isDragging) return
        pending = Pending(item, view, rawX, rawY, surface)
        launcher.touchInterceptor = ::intercept
    }

    fun startDrag(payload: DragPayload, view: View, rawX: Float, rawY: Float, source: Surface) {
        if (isDragging) return
        if (ctrl.isLocked) {
            Toast.makeText(launcher, R.string.home_layout_locked, Toast.LENGTH_SHORT).show()
            return
        }
        begin(payload, view, rawX, rawY, source)
        launcher.touchInterceptor = ::intercept
    }

    private fun begin(p: DragPayload, view: View, rawX: Float, rawY: Float, src: Surface) {
        isDragging = true
        payload = p
        source = src
        pagesAdded = 0
        launcher.popup.dismiss()
        if (ctrl.isInEditMode) ctrl.exitEditMode()
        when (p) {
            is DragPayload.Existing -> {
                val widget = p.item.type == ItemType.WIDGET || p.item.type == ItemType.SEARCH_WIDGET
                spanX = if (p.item.container == Container.DESKTOP) p.item.spanX else 1
                spanY = if (p.item.container == Container.DESKTOP) p.item.spanY else 1
                mergeable = Placement.isIconType(p.item.type)
                iconSized = !widget
                draggedId = p.item.id
            }
            is DragPayload.App, is DragPayload.Shortcut -> { spanX = 1; spanY = 1; mergeable = true; iconSized = true; draggedId = 0 }
            is DragPayload.Widget -> { spanX = p.spanX; spanY = p.spanY; mergeable = false; iconSized = false; draggedId = 0 }
            is DragPayload.BuiltIn -> {
                spanX = p.spanX; spanY = p.spanY; mergeable = false; iconSized = spanX == 1 && spanY == 1; draggedId = 0
            }
        }
        spanX = spanX.coerceIn(1, ctrl.config.columns)
        spanY = spanY.coerceIn(1, ctrl.config.rows)

        // Drag visual
        val bmp = snapshot(view)
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        var w = bmp?.width ?: (48 * dp).toInt()
        var h = bmp?.height ?: (48 * dp).toInt()
        var scale = 1f
        if (!iconSized) {
            // Widgets from the sheet: show at the size they will take on the grid.
            val cell = home.workspace.pageAt(home.workspace.currentPage)
            if (cell != null && cell.width > 0 && w > 0 && h > 0) {
                val tw = cell.cellWidth * spanX
                val th = cell.cellHeight * spanY
                scale = minOf(tw / w, th / h)
            }
        }
        val inside = rawX >= loc[0] && rawX <= loc[0] + view.width && rawY >= loc[1] && rawY <= loc[1] + view.height
        val sw = (w * scale).toInt().coerceAtLeast(1)
        val sh = (h * scale).toInt().coerceAtLeast(1)
        if (inside && view.width > 0 && view.height > 0) {
            offsetX = (rawX - loc[0]) * sw / view.width
            offsetY = (rawY - loc[1]) * sh / view.height
        } else {
            offsetX = sw / 2f; offsetY = sh / 2f
        }
        w = sw; h = sh
        val iv = ImageView(launcher).apply {
            if (bmp != null) setImageBitmap(bmp) else setImageDrawable(launcher.packageManager.defaultActivityIcon)
            scaleType = ImageView.ScaleType.FIT_XY
            alpha = 0.92f
            if (iconSized) { scaleX = 1.08f; scaleY = 1.08f }
            pivotX = offsetX; pivotY = offsetY
            elevation = 8 * dp
        }
        launcher.overlayLayer.addView(iv, FrameLayout.LayoutParams(w, h))
        dragView = iv

        if (p is DragPayload.Existing && (src == Surface.DESKTOP || src == Surface.DOCK)) {
            originalView = view
            view.visibility = View.INVISIBLE
        }

        if (prefs[Prefs.LF_DROP_TARGETS]) {
            val bar = DropTargetBar(launcher)
            val isApp = appKeyOf(p) != null
            bar.configure(canRemove = p is DragPayload.Existing && src != Surface.FOLDER, isApp = isApp)
            launcher.overlayLayer.addView(bar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, (56 * dp).toInt() + home.insetTop).apply { })
            bar.setPadding(0, home.insetTop, 0, 0)
            dropBar = bar
        }

        // Whatever view owned this touch stream (icon, drawer list, popup row) must let go.
        // Posted: startDrag may be called from inside that view's own touch dispatch.
        launcher.root.post {
            val now = SystemClock.uptimeMillis()
            val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, rawX, rawY, 0)
            launcher.root.dispatchTouchEvent(cancel)
            cancel.recycle()
        }

        home.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onMove(rawX, rawY)
    }

    private fun snapshot(v: View): Bitmap? {
        if (v.width <= 0 || v.height <= 0) return null
        return runCatching {
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            // Draw without the view's own transforms (it may be mid-animation).
            c.translate(-v.scrollX.toFloat(), -v.scrollY.toFloat())
            v.draw(c)
            b
        }.getOrNull()
    }

    // ---- Touch stream ----

    private fun intercept(ev: MotionEvent): Boolean {
        val p = pending
        if (p != null && !isDragging) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> if (hypot(ev.rawX - p.x, ev.rawY - p.y) > slop) {
                    pending = null
                    begin(DragPayload.Existing(p.item), p.view, ev.rawX, ev.rawY, p.surface)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                    pending = null
                    launcher.touchInterceptor = null
                }
            }
            return false
        }
        if (!isDragging) {
            launcher.touchInterceptor = null
            return false
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> onMove(ev.rawX, ev.rawY)
            MotionEvent.ACTION_UP -> drop(ev.rawX, ev.rawY)
            MotionEvent.ACTION_CANCEL -> cancel()
        }
        return true
    }

    fun cancelPending() {
        if (pending != null) {
            pending = null
            if (!isDragging) launcher.touchInterceptor = null
        }
    }

    private fun onMove(rawX: Float, rawY: Float) {
        lastRawX = rawX; lastRawY = rawY
        val dv = dragView ?: return
        dv.translationX = rawX - offsetX
        dv.translationY = rawY - offsetY
        val target = resolve(rawX, rawY)
        showPreview(target)
        updateEdgeDwell(rawX, rawY, target)
    }

    private fun showPreview(t: Target?) {
        val grid = t as? Target.Grid
        val cell = grid?.cell
        if (previewOn != null && previewOn !== cell) previewOn?.setDropPreview(null)
        previewOn = cell
        if (grid == null) return
        when (val d = grid.decision) {
            is DropDecision.Place -> cell?.setDropPreview(d.rect)
            is DropDecision.CreateFolder -> layout.get(d.targetId)?.let { cell?.setDropPreview(rectIn(it), folder = true) }
            is DropDecision.AddToFolder -> layout.get(d.folderId)?.let { cell?.setDropPreview(rectIn(it), folder = true) }
            DropDecision.Reject -> cell?.setDropPreview(null)
        }
    }

    private fun rectIn(item: LayoutItem): GridRect =
        if (item.container == Container.DOCK) GridRect(item.cellX * 2, 0, 1, 1) else Placement.rectOf(item)

    private fun resolve(rawX: Float, rawY: Float): Target? {
        dropBar?.hitTest(rawX, rawY)?.let { return Target.Bar(it) }
        val dv = dragView ?: return null
        // Drop position follows the centre of the drag visual.
        val cx = rawX - offsetX + dv.width / 2f
        val cy = rawY - offsetY + dv.height / 2f
        val items = layout.items.value
        val typeOf: (Long) -> ItemType? = { id -> layout.get(id)?.type }

        val dock = home.dock
        if (iconSized && dock.visibility == View.VISIBLE && contains(dock, rawX, rawY)) {
            val page = dock.currentPage
            val cell = dock.getChildAt(page) as? CellLayout ?: return null
            val loc = IntArray(2).also { cell.getLocationOnScreen(it) }
            val ux = cell.unitX(rawX - loc[0])
            val slot = floor(ux / 2f).toInt().coerceIn(0, ctrl.config.dockIcons - 1)
            val occ = Placement.dockOccupancy(items, page, ctrl.config.dockIcons)
            val owner = occ.ownerAt(slot * 2, 0)
            val nearCentre = abs(ux - (slot * 2 + 1)) < 0.6f
            val decision = DropPlanner.decide(
                occ, GridRect(slot * 2, 0, 1, 1), mergeable, draggedId,
                if (nearCentre) owner else 0L, typeOf, allowOverlap = false,
            )
            return Target.Grid(Container.DOCK, page, cell, decision)
        }

        val ws = home.workspace
        if (!contains(ws, rawX, rawY) && !contains(ws, rawX, cy)) return null
        val page = ws.currentPage
        val cell = ws.pageAt(page) ?: return null
        val loc = IntArray(2).also { cell.getLocationOnScreen(it) }
        val ux = cell.unitX(cx - loc[0])
        val uy = cell.unitY(cy - loc[1])
        val c = ctrl.config
        val occ = Placement.desktopOccupancy(items, page, c.columns, c.rows, c.subgrid)
        val fx = ux - spanX
        val fy = uy - spanY
        val proposed = if (c.subgrid) occ.snap(fx.roundToInt(), fy.roundToInt(), spanX, spanY)
        else occ.snap((fx / 2f).roundToInt() * 2, (fy / 2f).roundToInt() * 2, spanX, spanY)
        var centreOwner = 0L
        if (mergeable) {
            val o = occ.ownerAt(floor(ux).toInt(), floor(uy).toInt())
            val oi = if (o != 0L) layout.get(o) else null
            if (oi != null) {
                val r = Placement.rectOf(oi)
                if (abs(ux - (r.ux + r.uw / 2f)) < 0.7f && abs(uy - (r.uy + r.uh / 2f)) < 0.7f) centreOwner = o
            }
        }
        val decision = DropPlanner.decide(occ, proposed, mergeable, draggedId, centreOwner, typeOf, prefs[Prefs.HOME_OVERLAP_PLACING])
        return Target.Grid(Container.DESKTOP, page, cell, decision)
    }

    private fun contains(v: View, rawX: Float, rawY: Float): Boolean {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return rawX >= loc[0] && rawX < loc[0] + v.width && rawY >= loc[1] && rawY < loc[1] + v.height
    }

    // ---- Edge dwell: switch pages, or offer a new page past the last one ----

    private var edgeDir = 0
    private val flip = Runnable {
        val dir = edgeDir
        edgeDir = 0
        if (!isDragging || dir == 0) return@Runnable
        val ws = home.workspace
        val next = dir > 0
        if (ws.canScroll(next)) {
            ws.snapToPage(ws.currentPage + dir)
        } else if (next && !ctrl.isLocked) {
            // Past the last page: add one, unless the last page is an empty one we just made.
            val last = ws.pageCount - 1
            val lastEmpty = layout.items.value.none { it.container == Container.DESKTOP && it.screen == last && it.id != draggedId }
            if (!lastEmpty) {
                ctrl.addPage()
                pagesAdded++
                ws.snapToPage(ws.pageCount - 1)
            }
        }
        home.postDelayed({ if (isDragging) onMove(lastRawX, lastRawY) }, 450)
    }

    private fun updateEdgeDwell(rawX: Float, rawY: Float, target: Target?) {
        val ws = home.workspace
        val inWorkspace = target is Target.Grid && target.container == Container.DESKTOP
        val zone = 28 * dp
        val loc = IntArray(2).also { ws.getLocationOnScreen(it) }
        val dir = when {
            !inWorkspace -> 0
            rawX < loc[0] + zone -> -1
            rawX > loc[0] + ws.width - zone -> 1
            else -> 0
        }
        if (dir == edgeDir) return
        home.removeCallbacks(flip)
        edgeDir = dir
        if (dir != 0) home.postDelayed(flip, 650)
    }

    // ---- Drop ----

    private fun drop(rawX: Float, rawY: Float) {
        onMove(rawX, rawY)
        val p = payload ?: return end()
        val target = resolve(rawX, rawY)
        when (target) {
            is Target.Bar -> dropOnBar(p, target.t)
            is Target.Grid -> if (!apply(p, target)) {
                if (target.decision == DropDecision.Reject) Toast.makeText(launcher, R.string.home_no_room, Toast.LENGTH_SHORT).show()
            }
            null -> {}
        }
        end()
    }

    private fun cancel() = end()

    private fun end() {
        home.removeCallbacks(flip)
        edgeDir = 0
        previewOn?.setDropPreview(null)
        previewOn = null
        dragView?.let { launcher.overlayLayer.removeView(it) }
        dragView = null
        dropBar?.let { launcher.overlayLayer.removeView(it) }
        dropBar = null
        originalView?.visibility = View.VISIBLE
        originalView = null
        payload = null
        isDragging = false
        pending = null
        launcher.touchInterceptor = null
        if (pagesAdded > 0) ctrl.trimTrailingEmptyPages(pagesAdded)
        pagesAdded = 0
    }

    private fun dropOnBar(p: DragPayload, t: DropTargetBar.Target) {
        val key = appKeyOf(p)
        when (t) {
            DropTargetBar.Target.REMOVE -> if (p is DragPayload.Existing && source != Surface.FOLDER) ctrl.removeWithUndo(p.item)
            DropTargetBar.Target.UNINSTALL -> key?.let { AppActions.uninstall(launcher, it.component.packageName) }
            DropTargetBar.Target.APP_INFO -> key?.let { AppActions.openAppInfo(launcher, it) }
        }
    }

    private fun appKeyOf(p: DragPayload): AppKey? = when (p) {
        is DragPayload.App -> p.app.key
        is DragPayload.Existing -> if (p.item.type == ItemType.APP) p.item.appKey else null
        else -> null
    }

    /** Applies a grid drop. Returns false when nothing happened. */
    private fun apply(p: DragPayload, t: Target.Grid): Boolean {
        when (val d = t.decision) {
            DropDecision.Reject -> return false
            is DropDecision.Place -> {
                val rect = if (t.container == Container.DOCK) GridRect(d.rect.ux, 0, 1, 1) else d.rect
                place(p, t.container, t.screen, rect)
            }
            is DropDecision.CreateFolder -> {
                val target = layout.get(d.targetId) ?: return false
                val dropped = when (p) {
                    is DragPayload.Existing -> p.item
                    else -> place(p, target.container, target.screen, rectIn(target)) ?: return false
                }
                launcher.folders.createFolder(target, dropped)
            }
            is DropDecision.AddToFolder -> {
                val rank = layout.folderContents(d.folderId).size
                when (p) {
                    is DragPayload.Existing -> layout.update(p.item.copy(container = d.folderId, screen = 0, cellX = rank, cellY = 0, subX = 0, subY = 0, spanX = 1, spanY = 1))
                    else -> place(p, d.folderId, 0, GridRect(rank * 2, 0, 1, 1))
                }
            }
        }
        return true
    }

    /** Stores the payload at a position; returns the stored item (null when it is created later). */
    private fun place(p: DragPayload, container: Long, screen: Int, rect: GridRect): LayoutItem? {
        val base = LayoutItem(
            type = ItemType.APP, container = container, screen = screen,
            cellX = rect.cellX, cellY = rect.cellY, subX = rect.subX, subY = rect.subY,
            spanX = rect.spanX, spanY = rect.spanY,
        )
        return when (p) {
            is DragPayload.Existing -> {
                val moved = p.item.copy(
                    container = container, screen = screen, cellX = rect.cellX, cellY = rect.cellY,
                    subX = rect.subX, subY = rect.subY,
                    spanX = if (container == Container.DESKTOP && p.item.container == Container.DESKTOP) p.item.spanX else 1,
                    spanY = if (container == Container.DESKTOP && p.item.container == Container.DESKTOP) p.item.spanY else 1,
                )
                layout.update(moved)
                moved
            }
            is DragPayload.App -> layout.add(base.copy(appKey = p.app.key))
            is DragPayload.Shortcut -> {
                val si = p.shortcut
                val serial = launcher.app.apps.serialFor(si.userHandle)
                val component = si.activity ?: launcher.app.apps.findByPackage(si.`package`)
                    .firstOrNull { it.key.userSerial == serial }?.key?.component
                    ?: return null
                layout.add(
                    base.copy(
                        type = ItemType.DEEP_SHORTCUT, appKey = AppKey(component, serial),
                        intentUri = si.id, title = si.shortLabel?.toString(),
                    )
                )
            }
            is DragPayload.Widget -> {
                val serial = launcher.app.apps.serialFor(p.info.profile)
                val template = base.copy(type = ItemType.WIDGET, appKey = AppKey(p.info.provider, serial))
                launcher.widgets.bindDroppedWidget(p.info, template) { }
                null
            }
            is DragPayload.BuiltIn -> placeBuiltIn(p, base)
        }
    }

    private fun placeBuiltIn(p: DragPayload.BuiltIn, base: LayoutItem): LayoutItem? {
        if (p.kind.contains("search", ignoreCase = true)) {
            return layout.add(base.copy(type = ItemType.SEARCH_WIDGET))
        }
        // Launcher action / activity / app-or-folder shortcuts: pick the target, then store an
        // INTENT_SHORTCUT whose intentUri is the action value (see HomeControllerImpl.onItemClick).
        val intent = Intent(launcher, ActionPickerActivity::class.java)
        launcher.startForResult(intent) { code, data ->
            if (code != Activity.RESULT_OK || data == null) return@startForResult
            val value = data.getStringExtra(ActionPickerActivity.EXTRA_VALUE) ?: return@startForResult
            val label = data.getStringExtra(ActionPickerActivity.EXTRA_LABEL)
            val key = if (value.startsWith("app:")) AppKey.unflatten(value.removePrefix("app:")) else null
            val stored = base.copy(type = ItemType.INTENT_SHORTCUT, spanX = 1, spanY = 1, intentUri = value, title = label, appKey = key)
            // The spot may have been taken meanwhile.
            val c = ctrl.config
            val occ = Placement.desktopOccupancy(layout.items.value, stored.screen, c.columns, c.rows, c.subgrid)
            if (stored.container != Container.DESKTOP || occ.isFree(Placement.rectOf(stored))) layout.add(stored)
            else ctrl.findPlacement(1, 1)?.let { layout.add(stored.copy(screen = it.screen, cellX = it.cellX, cellY = it.cellY, subX = it.subX, subY = it.subY)) }
        }
        return null
    }
}
