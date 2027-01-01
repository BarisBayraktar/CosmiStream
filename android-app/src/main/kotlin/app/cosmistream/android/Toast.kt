package app.cosmistream.android

import android.content.Context

/** Toasts in the app's language: shadows `android.widget.Toast`, as [AlertDialog] does for dialogs. */
internal object Toast {
    const val LENGTH_SHORT = android.widget.Toast.LENGTH_SHORT
    const val LENGTH_LONG = android.widget.Toast.LENGTH_LONG

    fun makeText(ctx: Context, text: CharSequence?, duration: Int): android.widget.Toast =
        android.widget.Toast.makeText(ctx, if (text is String) AppI18n.t(text) else text, duration)
}
