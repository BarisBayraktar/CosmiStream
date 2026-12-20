package app.cosmistream.android.tv

import android.content.Context
import android.net.Uri
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram

/** Publishes profile-filtered CosmiStream rows to Android TV launchers. */
class HomeScreenPublisher(private val context: Context) {
    private val helper = PreviewChannelHelper(context)

    fun publishProgram(channelId: Long, item: TvHomeItem): Long {
        val builder = PreviewProgram.Builder()
            .setChannelId(channelId)
            .setType(item.type)
            .setTitle(item.title)
            .setDescription(item.description)
            .setIntentUri(buildMediaUri(item.id))
        safeHttpUri(item.poster)?.let(builder::setPosterArtUri)
        return helper.publishPreviewProgram(builder.build())
    }

    fun publishWatchNext(item: TvHomeItem): Long {
        val builder = WatchNextProgram.Builder()
            .setType(item.type)
            .setWatchNextType(item.watchNextType)
            .setTitle(item.title)
            .setDescription(item.description)
            .setIntentUri(buildMediaUri(item.id))
            .setLastEngagementTimeUtcMillis(System.currentTimeMillis())
        safeHttpUri(item.poster)?.let(builder::setPosterArtUri)
        return helper.publishWatchNextProgram(builder.build())
    }

    private fun buildMediaUri(id: String): Uri {
        val trimmed = id.trim()
        require(trimmed.isNotEmpty()) { "Media ID must not be blank" }
        return Uri.Builder()
            .scheme("cosmistream")
            .authority("media")
            .appendPath(trimmed)
            .build()
    }

    private fun safeHttpUri(raw: String?): Uri? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val uri = Uri.parse(trimmed)
        val scheme = uri.scheme?.lowercase()
        return if (scheme == "http" || scheme == "https") uri else null
    }
}

data class TvHomeItem(
    val id: String,
    val title: String,
    val description: String?,
    val poster: String?,
    val type: Int = TvContractCompat.PreviewPrograms.TYPE_MOVIE,
    val watchNextType: Int = TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
)
