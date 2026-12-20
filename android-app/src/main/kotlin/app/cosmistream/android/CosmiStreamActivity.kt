package app.cosmistream.android

import android.net.Uri
import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** Android/Android TV host. Media3 is the playback backend; shared integrations live in :core. */
class CosmiStreamActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val deepLinkId = parseMediaDeepLink(intent?.data)
        val suffix = deepLinkId?.let { "\nSelected media: $it" } ?: ""
        setContentView(TextView(this).apply {
            text = "CosmiStream 0.1.0-alpha\nHome · Discover · Library · Calendar · IPTV · Add-ons$suffix"
            textSize = 22f
            setPadding(48, 48, 48, 48)
        })
    }

    private fun parseMediaDeepLink(uri: Uri?): String? {
        if (uri == null) return null
        if (!uri.scheme.equals("cosmistream", ignoreCase = true)) return null
        if (!uri.host.equals("media", ignoreCase = true)) return null
        val segment = uri.pathSegments.singleOrNull()?.trim() ?: return null
        if (segment.isEmpty() || segment.length > 128) return null
        if (segment.any { it.isISOControl() }) return null
        return segment
    }
}
