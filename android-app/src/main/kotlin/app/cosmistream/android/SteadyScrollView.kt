package app.cosmistream.android

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * A ScrollView whose page doesn't jump under the user when its content changes: what is at the top of the screen stays
 * there when something above it appears, goes or changes height, and a page that was too short for a moment (its list
 * cleared and filled again) goes back to where it was. A page at its very top stays there.
 */
@SuppressLint("ViewConstructor")
internal class SteadyScrollView(context: Context) : ScrollView(context) {
    /** Where to go back to once the page is long enough again, or -1; where the short page left us; until when. */
    private var wanted = -1
    private var leftAt = 0
    private var until = 0L

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val before = scrollY
        val anchor = if (before > 0) anchor() else null
        val anchorTop = anchor?.let { topInPage(it) } ?: 0
        super.onLayout(changed, l, t, r, b)
        val page = getChildAt(0) ?: return
        val max = maxOf(0, page.height - (height - paddingTop - paddingBottom))
        // Scrolled by the layout itself: to a control that takes focus, say.
        if (scrollY != minOf(before, max)) {
            wanted = -1
            return
        }
        val now = SystemClock.uptimeMillis()
        if (wanted >= 0 && (now > until || before != leftAt)) wanted = -1
        val moved = if (anchor != null && anchor.height > 0) topInPage(anchor)?.minus(anchorTop) ?: 0 else 0
        val goal = goal(before, moved, wanted)
        val to = goal.coerceIn(0, max)
        if (to < goal) {
            if (wanted < 0) until = now + SHORT_MS
            wanted = goal
            leftAt = to
        } else wanted = -1
        if (to != scrollY) scrollTo(scrollX, to)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) wanted = -1
        return super.dispatchTouchEvent(ev)
    }

    /** The view at the top edge of the screen, as deep as the page's columns go. */
    private fun anchor(): View? {
        var at = getChildAt(0) ?: return null
        var top = at.top
        while (at is ViewGroup && (at === getChildAt(0) || (at is LinearLayout && at.orientation == LinearLayout.VERTICAL) || at is LazyRows.Slot)) {
            val group: ViewGroup = at
            val next = (0 until group.childCount).asSequence().map { group.getChildAt(it) }
                .firstOrNull { it.visibility != View.GONE && it.height > 0 && top + it.bottom > scrollY } ?: break
            top += next.top
            at = next
        }
        return at.takeIf { it !== getChildAt(0) }
    }

    /** [v]'s top in the page, or null when it is no longer part of it. */
    private fun topInPage(v: View): Int? {
        var y = 0
        var at: View = v
        while (at !== this) {
            if (at.visibility == View.GONE) return null
            y += at.top
            at = at.parent as? View ?: return null
        }
        return y
    }

    companion object {
        /** How long a page may be too short before its shorter form counts as the new one. */
        private const val SHORT_MS = 3_000L

        /** Where the page should be: it was at [before], what was at the top [moved], and it may still be on its way to [wanted]. */
        fun goal(before: Int, moved: Int, wanted: Int): Int = if (wanted >= 0) maxOf(wanted, before + moved) else before + moved
    }
}
