package org.openlauncher.home

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import org.openlauncher.DragPayload
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.Surface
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

/**
 * Drag and drop onto the home screen. Tracks the finger through [Launcher.touchInterceptor]
 * (so drags started in the drawer, a popup, a folder or the widget sheet keep working), draws
 * the drag visual in the overlay layer, previews the drop cell (pushing items aside live when it
 * is occupied) and applies the drop with an animation into the final cell.
 */
class DragManager(private val launcher: Launcher, private val ctrl: HomeControllerImpl) {

    var isDragging = false
        private set

    private val home get() = ctrl.home
    private val layout get() = launcher.app.layout
    private val prefs get() = launcher.app.prefs
    private val dp = launcher.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(launcher).scaledTouchSlop
    private val animate: Boolean get() = !prefs[Prefs.LF_DISABLE_ANIMATIONS]

    private class Pending(val item: LayoutItem, val view: View, val x: Float, val y: Float, val surface: Surface)
    private var pending: Pending? = null

    private var payload: DragPayload? = null
    private var source = Surface.DESKTOP
    private var dragView: ImageView? = null
    private var wiggle: DragWiggle? = null
    private var originalView: View? = null
    /** Root-relative top-left of the dragged view when the drag started (cancel flies back here). */
    private var originX = 0f
    private var originY = 0f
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
    /** Smoothed finger direction, steering which way a reorder pushes items. */
    private var hintX = 0f
    private var hintY = 0f
    private var previewOn: CellLayout? = null
    private var shownShifts: Map<Long, GridRect> = emptyMap()
    private var committedOn: CellLayout? = null
    private var dropBar: DropTargetBar? = null
    private var pagesAdded = 0

    /** Dwell tracking: folder creation and push-aside wait until the finger rests on a spot. */
    private var dwellKey: Any? = null
    private var dwellSince = 0L
    private val dwellCheck = Runnable { if (isDragging) onMove(lastRawX, lastRawY) }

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
        hintX = 0f; hintY = 0f
        dwellKey = null
        shownShifts = emptyMap()
        launcher.popup.dismiss()
        if (ctrl.isInEditMode) ctrl.exitEditMode()
        // The drop lands on the desktop, so whatever surface the drag came from must get out of the way.
        if (launcher.search.isOpen) launcher.search.close()
        if (launcher.drawer.isOpen) launcher.drawer.close(animate = false)
        if (launcher.folders.isOpen) launcher.folders.close(animate = false)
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
        val rootLoc = IntArray(2).also { launcher.overlayLayer.getLocationOnScreen(it) }
        originX = (loc[0] - rootLoc[0]).toFloat()
        originY = (loc[1] - rootLoc[1]).toFloat()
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
        wiggle = DragWiggle.start(launcher, p, view, iv, iconSized)

        if (p is DragPayload.Existing && (src == Surface.DESKTOP || src == Surface.DOCK)) {
            originalView = view
            view.visibility = View.INVISIBLE
        }

        if (prefs[Prefs.LF_DROP_TARGETS]) {
            val bar = DropTargetBar(launcher)
            val item = (p as? DragPayload.Existing)?.item
            val canRemove = item != null && src != Surface.FOLDER &&
                (item.container == Container.DESKTOP || item.container == Container.DOCK)
            val isApp = p is DragPayload.App || item?.type == ItemType.APP
            bar.configure(canRemove = canRemove, isApp = isApp, hasAppInfo = appKeyOf(p) != null)
            if (bar.hasTargets) {
                launcher.overlayLayer.addView(bar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, (56 * dp).toInt() + home.insetTop))
                bar.setPadding(0, home.insetTop, 0, 0)
                if (animate) { bar.alpha = 0f; bar.animate().alpha(1f).setDuration(150).start() }
                dropBar = bar
                // Room for the targets: the desktop shrinks away from the top while dragging.
                home.setDragZoom(true, animate) {
                    // The page shrinks under a resting finger: keep the preview on the zoomed grid.
                    if (dragView != null) onMove(lastRawX, lastRawY)
                }
            }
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
        lastRawX = rawX; lastRawY = rawY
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
        val dx = rawX - lastRawX
        val dy = rawY - lastRawY
        // Ignore jitter: a resting finger must not flip which way items are pushed.
        if (hypot(dx, dy) > 2 * dp) {
            hintX = hintX * 0.7f + dx * 0.3f
            hintY = hintY * 0.7f + dy * 0.3f
        }
        lastRawX = rawX; lastRawY = rawY
        val dv = dragView ?: return
        dv.translationX = rawX - offsetX
        dv.translationY = rawY - offsetY
        val target = resolve(rawX, rawY, allowFolder = true)
        showPreview(target)
        updateEdgeDwell(rawX, rawY, target)
    }

    /** Whether [t] has been the target long enough for a folder or a push-aside to show. */
    private fun dwelled(t: Target.Grid): Boolean {
        // Same spot = same outcome; a push-aside whose details shift with the drag direction counts as one.
        val d = t.decision
        val key = Triple(t.container, t.screen, if (d is DropDecision.Place) d.rect else d)
        val now = SystemClock.uptimeMillis()
        if (key != dwellKey) {
            dwellKey = key
            dwellSince = now
            home.removeCallbacks(dwellCheck)
            home.postDelayed(dwellCheck, DWELL_MS + 10)
            return false
        }
        return now - dwellSince >= DWELL_MS
    }

    private fun showPreview(t: Target?) {
        val grid = t as? Target.Grid
        val cell = grid?.cell
        if (previewOn != null && previewOn !== cell) {
            previewOn?.setDropPreview(null)
            setShifts(previewOn, emptyMap())
        }
        previewOn = cell
        if (grid == null || cell == null) { dwellKey = null; return }
        val d = grid.decision
        val plain = d is DropDecision.Place && d.moves.isEmpty()
        val stable = if (plain) { dwellKey = null; true } else dwelled(grid)
        when (d) {
            is DropDecision.Place -> {
                cell.setDropPreview(rectFor(grid.container, d.rect))
                setShifts(cell, if (stable) d.moves else emptyMap())
            }
            is DropDecision.CreateFolder, is DropDecision.AddToFolder -> {
                val id = if (d is DropDecision.CreateFolder) d.targetId else (d as DropDecision.AddToFolder).folderId
                setShifts(cell, emptyMap())
                val item = layout.get(id)
                if (stable && item != null) cell.setDropPreview(rectIn(item), folder = true) else cell.setDropPreview(null)
            }
            DropDecision.Reject -> { cell.setDropPreview(null); setShifts(cell, emptyMap()) }
        }
    }

    /** Pushes items aside visually (no layout change until the drop). */
    private fun setShifts(cell: CellLayout?, moves: Map<Long, GridRect>) {
        if (cell == null || moves == shownShifts) return
        shownShifts = moves
        val views = HashMap<View, GridRect>()
        for ((id, r) in moves) {
            val v = ctrl.viewFor(id) ?: continue
            if (v.parent === cell) views[v] = r
        }
        cell.previewShifts(views, animate)
    }

    /** Dock rects come from the planner in slot units; the dock cell takes them as is. */
    private fun rectFor(container: Long, r: GridRect): GridRect = if (container == Container.DOCK) GridRect(r.ux, 0, 1, 1) else r

    private fun rectIn(item: LayoutItem): GridRect =
        if (item.container == Container.DOCK) GridRect(item.cellX * 2, 0, 1, 1) else Placement.rectOf(item)

    /** [rawX]/[rawY] in [v]'s own (untransformed) coordinates, honouring ancestor scaling. */
    private fun local(v: View, rawX: Float, rawY: Float): Pair<Float, Float> {
        val loc = IntArray(2).also { v.getLocationOnScreen(it) }
        val s = cumulativeScale(v)
        return (rawX - loc[0]) / s to (rawY - loc[1]) / s
    }

    private fun cumulativeScale(v: View): Float {
        var s = 1f
        var p: View? = v
        while (p != null) { s *= p.scaleX; p = p.parent as? View }
        return if (s > 0f) s else 1f
    }

    private fun resolve(rawX: Float, rawY: Float, allowFolder: Boolean): Target? {
        dropBar?.hitTest(rawX, rawY)?.let { return Target.Bar(it) }
        val dv = dragView ?: return null
        // Drop position follows the centre of the drag visual.
        val cx = rawX - offsetX + dv.width / 2f
        val cy = rawY - offsetY + dv.height / 2f
        val items = layout.items.value
        val typeOf: (Long) -> ItemType? = { id -> layout.get(id)?.type }
        val overlap = prefs[Prefs.HOME_OVERLAP_PLACING]

        val dock = home.dock
        if (iconSized && dock.visibility == View.VISIBLE && contains(dock, rawX, rawY)) {
            val page = dock.currentPage
            val cell = dock.getChildAt(page) as? CellLayout ?: return null
            val (lx, ly) = local(cell, rawX, rawY)
            val su = cell.slotUnit(lx, ly)
            val slot = floor(su / 2f).toInt().coerceIn(0, ctrl.config.dockIcons - 1)
            val occ = Placement.dockOccupancy(items, page, ctrl.config.dockIcons)
            val owner = occ.ownerAt(slot * 2, 0)
            val nearCentre = abs(su - (slot * 2 + 1)) < 0.6f
            val along = if (cell.vertical) hintY else hintX
            val decision = DropPlanner.decide(
                occ, GridRect(slot * 2, 0, 1, 1), mergeable, draggedId,
                if (nearCentre && allowFolder) owner else 0L, typeOf, allowOverlap = false,
                reorder = true, hintX = along,
            )
            return Target.Grid(Container.DOCK, page, cell, decision)
        }

        val ws = home.workspace
        if (!contains(ws, rawX, rawY) && !contains(ws, rawX, cy)) return null
        val page = ws.currentPage
        val cell = ws.pageAt(page) ?: return null
        val (lx, ly) = local(cell, cx, cy)
        val ux = cell.unitX(lx)
        val uy = cell.unitY(ly)
        val c = ctrl.config
        val occ = Placement.desktopOccupancy(items, page, c.columns, c.rows, c.subgrid)
        val fx = ux - spanX
        val fy = uy - spanY
        // Subgrid: snap to the nearest half cell (whole cells favoured); otherwise to whole cells.
        val proposed = occ.snapPoint(fx, fy, spanX, spanY)
        var centreOwner = 0L
        if (mergeable && allowFolder) {
            val o = occ.ownerAt(floor(ux).toInt(), floor(uy).toInt())
            val oi = if (o != 0L) layout.get(o) else null
            if (oi != null) {
                // Folder zone: the middle of the icon. Nearer its edges the drop pushes it aside.
                val r = Placement.rectOf(oi)
                if (abs(ux - (r.ux + r.uw / 2f)) < 0.7f && abs(uy - (r.uy + r.uh / 2f)) < 0.7f) centreOwner = o
            }
        }
        val decision = DropPlanner.decide(
            occ, proposed, mergeable, draggedId, centreOwner, typeOf, overlap,
            reorder = !overlap, hintX = hintX, hintY = hintY,
        )
        return Target.Grid(Container.DESKTOP, page, cell, decision)
    }

    private fun contains(v: View, rawX: Float, rawY: Float): Boolean {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        val s = cumulativeScale(v)
        return rawX >= loc[0] && rawX < loc[0] + v.width * s && rawY >= loc[1] && rawY < loc[1] + v.height * s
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
        val wsW = ws.width * cumulativeScale(ws)
        val dir = when {
            !inWorkspace -> 0
            rawX < loc[0] + zone -> -1
            rawX > loc[0] + wsW - zone -> 1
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
        val p = payload ?: return end(Landing.Back)
        var target = resolve(rawX, rawY, allowFolder = true)
        // Folder creation needs a short rest on the icon; a quick drop pushes it aside instead.
        if (target is Target.Grid && target.decision.isFolder && !dwelled(target)) {
            target = resolve(rawX, rawY, allowFolder = false)
        }
        val landing: Landing = when (target) {
            is Target.Bar -> { dropOnBar(p, target.t); Landing.Vanish(barCentre(target.t)) }
            is Target.Grid -> {
                val l = apply(p, target)
                if (l == null && target.decision == DropDecision.Reject) {
                    Toast.makeText(launcher, R.string.home_no_room, Toast.LENGTH_SHORT).show()
                }
                l ?: Landing.Back
            }
            null -> Landing.Back
        }
        end(landing)
    }

    private fun cancel() = end(Landing.Back)

    /** Where the drag visual goes when the drag ends. */
    private sealed class Landing {
        /** Into a grid cell: [rect] in [cell]; [landedId] is the item whose view appears there. */
        data class Cell(val cell: CellLayout, val rect: GridRect, val landedId: Long) : Landing()
        /** Shrinks into a point (folder icon, drop target) and fades. */
        data class Vanish(val at: Pair<Float, Float>?) : Landing()
        /** Back to where it came from (cancel, no room). */
        object Back : Landing()
    }

    private val DropDecision.isFolder: Boolean get() = this is DropDecision.CreateFolder || this is DropDecision.AddToFolder

    private fun end(landing: Landing) {
        home.removeCallbacks(flip)
        home.removeCallbacks(dwellCheck)
        edgeDir = 0
        dwellKey = null
        val cell = previewOn
        cell?.setDropPreview(null)
        // Committed moves are already handed to the cell (holdForRelayout); otherwise undo the preview.
        if (committedOn !== cell) setShifts(cell, emptyMap())
        committedOn = null
        shownShifts = emptyMap()
        previewOn = null
        val dv = dragView
        dragView = null
        wiggle?.stop()
        wiggle = null
        dropBar?.let { bar ->
            if (animate) bar.animate().alpha(0f).setDuration(150).withEndAction { launcher.overlayLayer.removeView(bar) }.start()
            else launcher.overlayLayer.removeView(bar)
            home.setDragZoom(false, animate)
        }
        dropBar = null
        val orig = originalView
        originalView = null
        payload = null
        isDragging = false
        pending = null
        launcher.touchInterceptor = null
        if (pagesAdded > 0) ctrl.trimTrailingEmptyPages(pagesAdded)
        pagesAdded = 0
        if (dv == null) { orig?.visibility = View.VISIBLE; return }
        animateLanding(dv, landing, orig)
    }

    /** Root-relative bounds of [r] in [cell], ignoring transient scaling (the drop-target zoom). */
    private fun restingBounds(cell: CellLayout, r: GridRect): Rect {
        val b = cell.boundsOf(r)
        var x = 0f
        var y = 0f
        var v: View? = cell
        val root = launcher.overlayLayer.parent as? View
        while (v != null && v !== root) {
            x += v.left + v.translationX - ((v.parent as? View)?.scrollX ?: 0)
            y += v.top + v.translationY - ((v.parent as? View)?.scrollY ?: 0)
            v = v.parent as? View
        }
        b.offset(x.toInt(), y.toInt())
        return b
    }

    private fun barCentre(t: DropTargetBar.Target): Pair<Float, Float>? {
        val v = dropBar?.viewFor(t) ?: return null
        val r = Rect()
        if (!v.getGlobalVisibleRect(r)) return null
        val rootLoc = IntArray(2).also { launcher.overlayLayer.getLocationOnScreen(it) }
        return (r.exactCenterX() - rootLoc[0]) to (r.exactCenterY() - rootLoc[1])
    }

    private fun animateLanding(dv: ImageView, landing: Landing, orig: View?) {
        val overlay = launcher.overlayLayer
        val w = dv.width.toFloat().coerceAtLeast(1f)
        val h = dv.height.toFloat().coerceAtLeast(1f)
        // Re-pivot on the centre without moving the visual, so the centre can be animated directly.
        dv.translationX += (dv.pivotX - w / 2f) * (1f - dv.scaleX)
        dv.translationY += (dv.pivotY - h / 2f) * (1f - dv.scaleY)
        dv.pivotX = w / 2f; dv.pivotY = h / 2f
        var toCx: Float
        var toCy: Float
        var toScale = 1f
        var toAlpha = 1f
        var hideId = 0L
        when (landing) {
            is Landing.Cell -> {
                val b = restingBounds(landing.cell, landing.rect)
                toCx = b.exactCenterX(); toCy = b.exactCenterY()
                if (!iconSized) toScale = minOf(b.width() / w, b.height() / h)
                hideId = landing.landedId
            }
            is Landing.Vanish -> {
                val at = landing.at
                toCx = at?.first ?: (dv.translationX + w / 2f); toCy = at?.second ?: (dv.translationY + h / 2f)
                toScale = 0.3f; toAlpha = 0f
            }
            Landing.Back -> {
                if (orig != null) {
                    toCx = originX + w / 2f; toCy = originY + h / 2f
                    if (!iconSized) toScale = minOf(orig.width / w, orig.height / h).takeIf { it > 0f } ?: 1f
                } else {
                    toCx = dv.translationX + w / 2f; toCy = dv.translationY + h / 2f
                    toScale = 0.8f; toAlpha = 0f
                }
            }
        }
        val finish = {
            overlay.removeView(dv)
            orig?.visibility = View.VISIBLE
            if (hideId != 0L) ctrl.viewFor(hideId)?.visibility = View.VISIBLE
        }
        if (!animate) { finish(); return }
        val fx = dv.translationX; val fy = dv.translationY
        val tx = toCx - w / 2f; val ty = toCy - h / 2f
        val fs = dv.scaleX; val fa = dv.alpha
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (landing is Landing.Back) 260 else 200
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener {
                val f = it.animatedValue as Float
                dv.translationX = fx + (tx - fx) * f
                dv.translationY = fy + (ty - fy) * f
                val s = fs + (toScale - fs) * f
                dv.scaleX = s; dv.scaleY = s
                dv.alpha = fa + (toAlpha - fa) * f
                // The real view may be (re)bound mid-flight; keep it hidden under the visual.
                if (hideId != 0L) ctrl.viewFor(hideId)?.let { v -> if (v !== orig) v.visibility = View.INVISIBLE }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = finish()
            })
            start()
        }
    }

    private fun dropOnBar(p: DragPayload, t: DropTargetBar.Target) {
        val key = appKeyOf(p)
        when (t) {
            DropTargetBar.Target.REMOVE -> if (p is DragPayload.Existing && source != Surface.FOLDER) ctrl.removeWithUndo(p.item)
            DropTargetBar.Target.UNINSTALL -> key?.let { AppActions.uninstall(launcher, it.component.packageName) }
            DropTargetBar.Target.APP_INFO -> key?.let { AppActions.openAppInfo(launcher, it) }
        }
    }

    /** App behind the payload: apps and pinned shortcuts (App info), see [DropTargetBar]. */
    private fun appKeyOf(p: DragPayload): AppKey? = when (p) {
        is DragPayload.App -> p.app.key
        is DragPayload.Existing -> if (p.item.type == ItemType.APP || p.item.type == ItemType.DEEP_SHORTCUT) p.item.appKey else null
        is DragPayload.Shortcut -> p.shortcut.activity?.let { AppKey(it, launcher.app.apps.serialFor(p.shortcut.userHandle)) }
        else -> null
    }

    /** Applies a grid drop. Returns where the visual should land, or null when nothing happened. */
    private fun apply(p: DragPayload, t: Target.Grid): Landing? {
        when (val d = t.decision) {
            DropDecision.Reject -> return null
            is DropDecision.Place -> {
                val rect = rectFor(t.container, d.rect)
                if (d.moves.isNotEmpty()) {
                    // Pushed items slide from wherever they are drawn now into their new cells.
                    t.cell.holdForRelayout(d.moves.keys.mapNotNull { ctrl.viewFor(it) }, animate)
                    committedOn = t.cell
                    commitMoves(t.container, t.screen, d.moves)
                }
                val stored = place(p, t.container, t.screen, rect)
                return Landing.Cell(t.cell, rect, stored?.id ?: 0L)
            }
            is DropDecision.CreateFolder -> {
                val target = layout.get(d.targetId) ?: return null
                val dropped = when (p) {
                    is DragPayload.Existing -> p.item
                    else -> place(p, target.container, target.screen, rectIn(target)) ?: return null
                }
                launcher.folders.createFolder(target, dropped)
                return Landing.Vanish(cellCentre(t.cell, rectIn(target)))
            }
            is DropDecision.AddToFolder -> {
                val item = when (p) {
                    is DragPayload.Existing -> p.item
                    is DragPayload.App -> LayoutItem(type = ItemType.APP, container = d.folderId, appKey = p.app.key)
                    is DragPayload.Shortcut -> shortcutItem(p, LayoutItem(type = ItemType.APP, container = d.folderId)) ?: return null
                    else -> return null
                }
                org.openlauncher.folder.FolderActions.addToFolder(launcher, d.folderId, item)
                val folder = layout.get(d.folderId)
                return Landing.Vanish(folder?.let { cellCentre(t.cell, rectIn(it)) })
            }
        }
    }

    private fun cellCentre(cell: CellLayout, r: GridRect): Pair<Float, Float> {
        val b = restingBounds(cell, r)
        return b.exactCenterX() to b.exactCenterY()
    }

    /** Stores the items a reorder pushed aside. */
    private fun commitMoves(container: Long, screen: Int, moves: Map<Long, GridRect>) {
        val changed = moves.mapNotNull { (id, r) ->
            val it = layout.get(id) ?: return@mapNotNull null
            if (it.container != container || it.screen != screen) return@mapNotNull null
            if (container == Container.DOCK) it.copy(cellX = r.ux / 2)
            else it.copy(cellX = r.cellX, cellY = r.cellY, subX = r.subX, subY = r.subY)
        }
        layout.updateAll(changed)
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
                val current = layout.get(p.item.id) ?: p.item
                val moved = current.copy(
                    container = container, screen = screen, cellX = rect.cellX, cellY = rect.cellY,
                    subX = rect.subX, subY = rect.subY,
                    spanX = if (container == Container.DESKTOP && current.container == Container.DESKTOP) current.spanX else 1,
                    spanY = if (container == Container.DESKTOP && current.container == Container.DESKTOP) current.spanY else 1,
                )
                layout.update(moved)
                moved
            }
            is DragPayload.App -> layout.add(base.copy(appKey = p.app.key))
            is DragPayload.Shortcut -> shortcutItem(p, base)?.let { layout.add(it) }
            is DragPayload.Widget -> {
                val serial = launcher.app.apps.serialFor(p.info.profile)
                val template = base.copy(type = ItemType.WIDGET, appKey = AppKey(p.info.provider, serial))
                launcher.widgets.bindDroppedWidget(p.info, template) { }
                null
            }
            is DragPayload.BuiltIn -> placeBuiltIn(p, base)
        }
    }

    private fun shortcutItem(p: DragPayload.Shortcut, base: LayoutItem): LayoutItem? {
        val si = p.shortcut
        val serial = launcher.app.apps.serialFor(si.userHandle)
        val component = si.activity ?: launcher.app.apps.findByPackage(si.`package`)
            .firstOrNull { it.key.userSerial == serial }?.key?.component
            ?: return null
        return base.copy(
            type = ItemType.DEEP_SHORTCUT, appKey = AppKey(component, serial),
            intentUri = si.id, title = si.shortLabel?.toString(),
        )
    }

    private fun placeBuiltIn(p: DragPayload.BuiltIn, base: LayoutItem): LayoutItem? {
        // The widgets package owns every built-in kind (search bar, launcher action, activity,
        // apps-or-folder, legacy create-shortcut); shortcut kinds open a picker and store later.
        launcher.widgets.createBuiltInItem(p.kind, base) { }
        return null
    }

    private companion object {
        /** Rest needed on an icon before a drop makes a folder, and before items are pushed aside. */
        const val DWELL_MS = 160L
    }
}
