package org.openlauncher.drawer

import android.annotation.SuppressLint
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.openlauncher.data.DrawerStyle
import org.openlauncher.ui.IconView

/** Adapter for the Vertical (grid) and List styles, and for drawer folder windows. */
class DrawerAdapter(private val cells: DrawerCells, private val listStyle: Boolean) :
    RecyclerView.Adapter<DrawerAdapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view)

    var items: List<DrawerItem> = emptyList()
        private set

    @SuppressLint("NotifyDataSetChanged")
    fun submit(list: List<DrawerItem>) {
        items = list
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size

    override fun getItemViewType(position: Int): Int = when (items[position]) {
        is DrawerItem.Chips -> T_CHIPS
        is DrawerItem.Frequent -> T_FREQUENT
        DrawerItem.Divider -> T_DIVIDER
        DrawerItem.Cards -> T_CARDS
        is DrawerItem.App, is DrawerItem.Folder -> if (listStyle) T_ROW else T_CELL
        is DrawerItem.SearchEverywhere -> T_SEARCH
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH = VH(
        when (viewType) {
            T_CHIPS -> cells.newChipsRow()
            T_FREQUENT -> cells.newFrequentRow()
            T_DIVIDER -> cells.newDivider()
            T_CARDS -> cells.newCardsSlot()
            T_ROW -> cells.newListRow()
            T_SEARCH -> cells.newSearchEverywhere()
            else -> cells.newIconView().apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
        }
    )

    override fun onBindViewHolder(holder: VH, position: Int) {
        val v = holder.itemView
        when (val item = items[position]) {
            is DrawerItem.Chips -> cells.bindChips(v as HorizontalScrollView, item.chips)
            is DrawerItem.Frequent -> cells.bindFrequent(v as LinearLayout, item.apps)
            DrawerItem.Divider -> Unit
            DrawerItem.Cards -> cells.bindCards(v as android.widget.FrameLayout)
            is DrawerItem.App, is DrawerItem.Folder ->
                if (listStyle) cells.bindListRow(v as LinearLayout, item) else cells.bindCell(v as IconView, item)
            is DrawerItem.SearchEverywhere -> cells.bindSearchEverywhere(v as TextView, item)
        }
    }

    /** Grid span lookup: cells take one column, everything else the whole row. */
    fun spanLookup(spanCount: Int) = object : GridLayoutManager.SpanSizeLookup() {
        override fun getSpanSize(position: Int) = if (items.getOrNull(position)?.isCell == true) 1 else spanCount
    }

    companion object {
        const val T_CHIPS = 0
        const val T_FREQUENT = 1
        const val T_DIVIDER = 2
        const val T_CELL = 3
        const val T_ROW = 4
        const val T_SEARCH = 5
        const val T_CARDS = 6

        fun isListStyle(style: DrawerStyle) = style == DrawerStyle.LIST
    }
}

/** Adapter for the Horizontal style: one [DrawerPageView] per page of rows × columns. */
class DrawerPagesAdapter(private val cells: DrawerCells, private val rows: Int, private val columns: Int) :
    RecyclerView.Adapter<DrawerPagesAdapter.VH>() {

    class VH(val page: DrawerPageView) : RecyclerView.ViewHolder(page)

    var pages: List<List<DrawerItem>> = listOf(emptyList())
        private set

    @SuppressLint("NotifyDataSetChanged")
    fun submit(list: List<List<DrawerItem>>) {
        pages = list
        notifyDataSetChanged()
    }

    override fun getItemCount() = pages.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = VH(
        DrawerPageView(parent.context, rows, columns).apply {
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
    )

    override fun onBindViewHolder(holder: VH, position: Int) {
        val page = holder.page
        val items = pages[position]
        while (page.childCount < items.size) page.addView(cells.newIconView())
        for (i in 0 until page.childCount) {
            val v = page.getChildAt(i) as IconView
            val item = items.getOrNull(i)
            if (item != null) {
                cells.bindCell(v, item); v.visibility = View.VISIBLE
            } else {
                v.tag = null; v.visibility = View.GONE
            }
        }
    }
}

/** A fixed rows × columns grid filling its whole size; children are laid out in reading order. */
@SuppressLint("ViewConstructor")
class DrawerPageView(context: android.content.Context, private val rows: Int, private val columns: Int) : ViewGroup(context) {

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val cellW = (w - paddingLeft - paddingRight) / columns
        val cellH = (h - paddingTop - paddingBottom) / rows
        for (i in 0 until childCount) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(cellW.coerceAtLeast(0), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(cellH.coerceAtLeast(0), MeasureSpec.AT_MOST),
            )
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cellW = (width - paddingLeft - paddingRight) / columns
        val cellH = (height - paddingTop - paddingBottom) / rows
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.visibility == GONE) continue
            val col = i % columns
            val row = i / columns
            if (row >= rows) { c.layout(0, 0, 0, 0); continue }
            val x = paddingLeft + (if (rtl) columns - 1 - col else col) * cellW
            val y = paddingTop + row * cellH + (cellH - c.measuredHeight) / 2
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
        }
    }
}
