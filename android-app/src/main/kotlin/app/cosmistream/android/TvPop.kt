package app.cosmistream.android

import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.view.View

/**
 * The TV focus pop, as CosmiStreamActivity's applyTvFocusScale does it: the focused view grows (a transform, so no
 * layout pass, and cheap enough for the Smooth profile too), with no ring, glow or shadow. Its parents must not clip
 * their children.
 */
internal object TvPop {
    /** Cards, buttons and chips as on the main screens; full-width rows grow less. */
    const val CARD = 1.06f
    const val BUTTON = 1.06f
    const val CHIP = 1.05f
    const val ROW = 1.03f

    fun apply(v: View, scale: Float, smooth: Boolean) {
        v.setOnFocusChangeListener { view, hasFocus ->
            view.animate().cancel()
            if (hasFocus) {
                // Kept comfortably inside the viewport, with room for the growth.
                val pad = (28 * view.resources.displayMetrics.density).toInt()
                view.requestRectangleOnScreen(Rect(-pad, -pad, view.width + pad, view.height + pad), false)
            }
            // Lifted above its neighbours, but without a shadow: the GPU would draw one on every frame of the pop.
            if (Build.VERSION.SDK_INT >= 28 && view.outlineSpotShadowColor != Color.TRANSPARENT) {
                view.outlineSpotShadowColor = Color.TRANSPARENT
                view.outlineAmbientShadowColor = Color.TRANSPARENT
            }
            view.translationZ = if (!smooth && hasFocus) view.resources.displayMetrics.density else 0f
            view.animate()
                .scaleX(if (hasFocus) scale else 1f)
                .scaleY(if (hasFocus) scale else 1f)
                .setDuration(110L)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
        }
    }
}
