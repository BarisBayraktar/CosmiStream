package app.cosmistream.android

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * The rows of a long page: every row has its place in [container] at once, but its views exist only near the screen.
 * A TV box can neither build thousands of views in a frame nor keep their posters in memory.
 *
 * Rows within [BUILD_SCREENS] of the screen are built (so D-pad focus always finds the next one), a few per frame;
 * rows further than [DROP_SCREENS] away are emptied again, keeping their height, unless they hold focus. [build]
 * runs again for a dropped row, so it must show the state of that moment.
 */
internal class LazyRows(
    private val container: LinearLayout,
    count: Int,
    gap: Int,
    initial: Int,
    private val perFrame: Int,
    private val build: (Int) -> View,
    /** What every row is expected to measure, when known: the page then has its full height before the first layout. */
    rowHeight: Int = 0,
    /** A row to build right away wherever it is: the one that is about to take focus. */
    through: Int = -1,
) : View.OnAttachStateChangeListener, ViewTreeObserver.OnScrollChangedListener, View.OnLayoutChangeListener {

    /** A row's place. */
    class Slot(context: Context, val index: Int, private val make: () -> View) : FrameLayout(context) {
        init {
            clipChildren = false
            clipToPadding = false
        }

        val built: Boolean get() = childCount > 0

        fun ensureBuilt() {
            if (built) return
            minimumHeight = 0
            val row = make()
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        fun drop() {
            if (!built || height <= 0 || hasFocus()) return
            minimumHeight = height
            removeAllViews()
        }
    }

    private val slots = List(count) { i -> Slot(container.context, i) { build(i) } }
    private var queued = false
    private val where = IntArray(2)
    private val update = Runnable {
        queued = false
        update()
    }

    init {
        for ((i, slot) in slots.withIndex()) {
            container.addView(slot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = gap })
            slot.minimumHeight = rowHeight
            if (i < initial || i == through) slot.ensureBuilt()
        }
        container.addOnAttachStateChangeListener(this)
        container.addOnLayoutChangeListener(this)
        if (container.isAttachedToWindow) onViewAttachedToWindow(container)
    }

    override fun onViewAttachedToWindow(v: View) {
        v.viewTreeObserver.addOnScrollChangedListener(this)
        queue()
    }

    override fun onViewDetachedFromWindow(v: View) {
        v.viewTreeObserver.removeOnScrollChangedListener(this)
        v.removeCallbacks(update)
        queued = false
    }

    override fun onScrollChanged() = queue()

    override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) = queue()

    private fun queue() {
        if (queued || !container.isAttachedToWindow) return
        queued = true
        container.postOnAnimation(update)
    }

    private fun update() {
        if (!container.isAttachedToWindow) return
        // Rows never built yet stand at the height of those that were, so the page scrolls to where it should.
        var sum = 0
        var n = 0
        for (s in slots) if (s.built && s.height > 0) {
            sum += s.height
            n++
        }
        if (n == 0) return // not laid out yet: the layout listener comes back
        val estimate = sum / n
        for (s in slots) if (!s.built && s.minimumHeight == 0) s.minimumHeight = estimate
        container.getLocationInWindow(where)
        val screen = container.resources.displayMetrics.heightPixels
        var budget = perFrame
        var more = false
        var y = where[1] + container.paddingTop
        for (s in slots) {
            val h = if (s.height > 0) s.height else estimate
            val top = y
            y = top + h + (s.layoutParams as LinearLayout.LayoutParams).bottomMargin
            when (action(top, top + h, screen)) {
                Action.NOW -> s.ensureBuilt()
                Action.BUILD -> if (!s.built) {
                    if (budget > 0) {
                        budget--
                        s.ensureBuilt()
                    } else more = true
                }
                Action.DROP -> s.drop()
                Action.KEEP -> {}
            }
        }
        if (more) queue()
    }

    enum class Action { NOW, BUILD, KEEP, DROP }

    companion object {
        private const val BUILD_SCREENS = 1f
        private const val DROP_SCREENS = 3f

        /** What to do with a row covering [top]..[bottom] of a screen [screen] pixels high. */
        fun action(top: Int, bottom: Int, screen: Int): Action {
            val away = when {
                bottom < 0 -> -bottom
                top > screen -> top - screen
                else -> 0
            }
            return when {
                away == 0 -> Action.NOW
                away <= screen * BUILD_SCREENS -> Action.BUILD
                away > screen * DROP_SCREENS -> Action.DROP
                else -> Action.KEEP
            }
        }
    }
}
