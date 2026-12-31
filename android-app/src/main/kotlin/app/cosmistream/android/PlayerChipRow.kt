package app.cosmistream.android

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.widget.LinearLayout

/**
 * The phone player's row of buttons, made to fit the screen it is on: roomy where there is space, then with tighter
 * spacing, and what still doesn't fit is behind the [more] button at the end, so nothing is out of sight unnoticed.
 * Phones get [PHONE_BUTTONS] at most: a full row is hard to read there, and the panel's tabs lead to all the others.
 */
@SuppressLint("ViewConstructor")
internal class PlayerChipRow(ctx: Context) : LinearLayout(ctx) {
    /** Shown last, only while [overflow] isn't empty. */
    private var more: View? = null
    /** The buttons that go first when space is short; the others follow from the end of the row. */
    private var leastUsed: List<View> = emptyList()
    /** The buttons that found no room. */
    var overflow: List<View> = emptyList(); private set
    private var last = Plan(false, emptySet())
    private val d = resources.displayMetrics.density

    init { orientation = HORIZONTAL }

    fun setUp(more: View, leastUsed: List<View>) {
        this.more = more
        this.leastUsed = leastUsed
    }

    private fun chips(): List<View> = (0 until childCount).map(::getChildAt).filter { it !== more && it.visibility != GONE }

    private fun natural(v: View): Int {
        v.measure(FREE, FREE)
        return v.measuredWidth - v.paddingLeft - v.paddingRight
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val moreView = more
        if (moreView == null || MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED) {
            super.onMeasure(widthSpec, heightSpec)
            return
        }
        val room = MeasureSpec.getSize(widthSpec)
        val chips = chips()
        val widths = chips.map(::natural)
        val order = leastUsed.map(chips::indexOf).filter { it >= 0 }.let { first -> first + chips.indices.reversed().filter { it !in first } }
        fun plan(space: Int) = fit(widths, order, natural(moreView), space, px(ROOMY), px(TIGHT), px(ROOMY_GAP), px(TIGHT_GAP),
            if (room < px(PHONE_WIDTH)) PHONE_BUTTONS else Int.MAX_VALUE)
        var plan = plan(room)
        // The number of peers changes every second: buttons only come back once there is clearly room for them.
        if (plan.hidden.size < last.hidden.size || last.tight && !plan.tight) plan = plan(room - px(SLACK))
        last = plan
        overflow = chips.filterIndexed { i, _ -> i in plan.hidden }
        val pad = px(if (plan.tight) TIGHT else ROOMY)
        var width = 0
        var height = 0
        for (v in shown(chips)) {
            if (v.paddingLeft != pad) v.setPadding(pad, v.paddingTop, pad, v.paddingBottom)
            v.measure(FREE, FREE)
            width += v.measuredWidth + if (width > 0) gap() else 0
            height = maxOf(height, v.measuredHeight)
        }
        setMeasuredDimension(minOf(width, room), height)
    }

    private fun shown(chips: List<View>): List<View> =
        if (overflow.isEmpty()) chips else chips.filter { it !in overflow } + listOfNotNull(more)

    private fun gap() = px(if (last.tight) TIGHT_GAP else ROOMY_GAP)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (more == null) return super.onLayout(changed, l, t, r, b)
        val shown = shown(chips())
        // Without a size a view is neither drawn nor touched.
        for (i in 0 until childCount) getChildAt(i).let { if (it !in shown) it.layout(0, 0, 0, 0) }
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        var x = 0
        for (v in shown) {
            val left = if (rtl) width - x - v.measuredWidth else x
            val top = (height - v.measuredHeight) / 2
            v.layout(left, top, left + v.measuredWidth, top + v.measuredHeight)
            x += v.measuredWidth + gap()
        }
    }

    private fun px(dp: Int) = (dp * d + 0.5f).toInt()

    /** How the row is laid out: [tight] spacing, and the buttons (by place) that go behind the last one. */
    data class Plan(val tight: Boolean, val hidden: Set<Int>)

    companion object {
        private const val ROOMY = 14
        private const val TIGHT = 9
        private const val ROOMY_GAP = 6
        private const val TIGHT_GAP = 3
        private const val SLACK = 24
        private const val PHONE_WIDTH = 960
        private const val PHONE_BUTTONS = 5
        /** A measure spec without a limit (UNSPECIFIED, 0). */
        private const val FREE = 0

        /** [widths]: the buttons without their side padding; [order]: which to give up first; [max]: how many, "More" included. */
        fun fit(widths: List<Int>, order: List<Int>, more: Int, room: Int, roomy: Int, tight: Int, roomyGap: Int, tightGap: Int,
                max: Int = Int.MAX_VALUE): Plan {
            fun total(shown: List<Int>, pad: Int, gap: Int) = shown.sumOf { it + 2 * pad } + gap * (shown.size - 1).coerceAtLeast(0)
            if (widths.size <= max) {
                if (total(widths, roomy, roomyGap) <= room) return Plan(false, emptySet())
                if (total(widths, tight, tightGap) <= room) return Plan(true, emptySet())
            }
            val hidden = LinkedHashSet<Int>()
            for (i in order) {
                hidden += i
                val shown = widths.filterIndexed { n, _ -> n !in hidden } + more
                if (shown.size > max) continue
                if (total(shown, roomy, roomyGap) <= room) return Plan(false, hidden)
                if (total(shown, tight, tightGap) <= room) break
            }
            return Plan(true, hidden)
        }
    }
}
