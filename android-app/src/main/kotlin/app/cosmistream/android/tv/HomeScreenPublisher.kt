package app.cosmistream.android.tv

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import app.cosmistream.android.R

/**
 * Publishes and synchronizes:
 *  1) Android TV launcher "Play Next" ("Sıradakine geç") row via [TvContractCompat.WatchNextPrograms]
 *  2) Android TV launcher Home Screen channel ("CosmiStream") via [PreviewChannelHelper] (Stremio / Nuvio style)
 */
class HomeScreenPublisher(private val context: Context) {
    private val appContext = context.applicationContext
    private val helper by lazy { PreviewChannelHelper(appContext) }

    private fun isTvHomeSupported(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val pm = appContext.packageManager ?: return false
        val mode = appContext.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK
        return mode == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION ||
            pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }

    /**
     * Creates or updates the default "CosmiStream" Android TV Home screen channel and populates it
     * with [items] (replacing stale entries cleanly, never duplicating the channel).
     *
     * Must be called off the main thread.
     */
    fun syncHomeChannel(items: List<TvHomeItem>, channelName: String = "CosmiStream") {
        if (!isTvHomeSupported() || items.isEmpty()) return
        val cr = appContext.contentResolver ?: return
        val channelId = ensureDefaultChannel(channelName)
        if (channelId <= 0L) return

        // Replace existing programs on this channel cleanly so order & posters stay fresh.
        runCatching {
            val proj = arrayOf(
                TvContractCompat.PreviewPrograms._ID,
                TvContractCompat.PreviewPrograms.COLUMN_CHANNEL_ID
            )
            cr.query(TvContractCompat.PreviewPrograms.CONTENT_URI, proj, null, null, null)?.use { c ->
                val idIdx = c.getColumnIndex(TvContractCompat.PreviewPrograms._ID)
                val chIdx = c.getColumnIndex(TvContractCompat.PreviewPrograms.COLUMN_CHANNEL_ID)
                while (c.moveToNext()) {
                    if (idIdx < 0 || chIdx < 0) continue
                    if (c.getLong(chIdx) == channelId) {
                        val progId = c.getLong(idIdx)
                        runCatching { cr.delete(TvContractCompat.buildPreviewProgramUri(progId), null, null) }
                    }
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "Preview channel cleanup failed: ${err.message}")
        }

        val desired = items.take(MAX_CHANNEL_PROGRAMS)
        desired.forEachIndexed { idx, item ->
            runCatching {
                val builder = PreviewProgram.Builder()
                    .setChannelId(channelId)
                    .setType(item.type)
                    .setTitle(item.title)
                    .setInternalProviderId(item.id)
                    .setWeight(desired.size - idx)
                    .setIntentUri(resolveIntentUri(item))
                item.description?.takeIf { it.isNotBlank() }?.let(builder::setDescription)
                val posterUri = safeHttpUri(item.poster)
                val wideUri = safeHttpUri(item.backdrop)
                when {
                    posterUri != null -> {
                        builder.setPosterArtUri(posterUri)
                        builder.setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3)
                    }
                    wideUri != null -> {
                        builder.setPosterArtUri(wideUri)
                        builder.setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9)
                    }
                }
                helper.publishPreviewProgram(builder.build())
            }.onFailure { err ->
                Log.w(TAG, "Preview program publish failed for ${item.id}: ${err.message}")
            }
        }
    }

    private fun ensureDefaultChannel(displayName: String): Long {
        val existing = runCatching { helper.allChannels }.getOrNull().orEmpty()
        val found = existing.firstOrNull { it.internalProviderId == HOME_CHANNEL_PROVIDER_ID }
            ?: existing.firstOrNull()
        val logo = runCatching { BitmapFactory.decodeResource(appContext.resources, R.mipmap.ic_launcher) }.getOrNull()
        val channelBuilder = PreviewChannel.Builder()
            .setDisplayName(displayName)
            .setDescription("Popular movies and series on CosmiStream")
            .setAppLinkIntentUri(Uri.parse("cosmistream://home"))
            .setInternalProviderId(HOME_CHANNEL_PROVIDER_ID)
        if (logo != null) channelBuilder.setLogo(logo)
        val channel = channelBuilder.build()

        if (found != null) {
            runCatching { helper.updatePreviewChannel(found.id, channel) }
            if (!found.isBrowsable) {
                runCatching { TvContractCompat.requestChannelBrowsable(appContext, found.id) }
            }
            return found.id
        }
        val createdId = runCatching { helper.publishDefaultChannel(channel) }.getOrDefault(-1L)
        if (createdId > 0L) {
            runCatching { TvContractCompat.requestChannelBrowsable(appContext, createdId) }
        }
        return createdId
    }

    fun publishProgram(channelId: Long, item: TvHomeItem): Long {
        if (!isTvHomeSupported()) return -1L
        val builder = PreviewProgram.Builder()
            .setChannelId(channelId)
            .setType(item.type)
            .setTitle(item.title)
            .setDescription(item.description)
            .setIntentUri(resolveIntentUri(item))
        safeHttpUri(item.poster)?.let(builder::setPosterArtUri)
        return runCatching { helper.publishPreviewProgram(builder.build()) }.getOrDefault(-1L)
    }

    fun publishWatchNext(item: TvHomeItem): Long {
        if (!isTvHomeSupported()) return -1L
        val program = buildWatchNextProgram(item)
        return runCatching { helper.publishWatchNextProgram(program) }.getOrDefault(-1L)
    }

    /**
     * Synchronizes Android TV's "Play Next" ("Sıradakine geç") row with [items]:
     * inserts new entries, updates existing ones in place (by `internalProviderId`),
     * and deletes any entries that were finished or dismissed with "Stop watching".
     *
     * Must be called off the main thread.
     */
    fun syncWatchNext(items: List<TvHomeItem>) {
        if (!isTvHomeSupported()) return
        val cr = appContext.contentResolver ?: return
        val existing = LinkedHashMap<String, Long>()
        runCatching {
            val proj = arrayOf(
                TvContractCompat.WatchNextPrograms._ID,
                TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID
            )
            cr.query(TvContractCompat.WatchNextPrograms.CONTENT_URI, proj, null, null, null)?.use { c ->
                val idIdx = c.getColumnIndex(TvContractCompat.WatchNextPrograms._ID)
                val provIdx = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID)
                while (c.moveToNext()) {
                    if (idIdx < 0 || provIdx < 0) continue
                    val rowId = c.getLong(idIdx)
                    val provId = c.getString(provIdx)?.takeIf { it.isNotBlank() }
                    if (provId != null) {
                        val prev = existing.put(provId, rowId)
                        if (prev != null) {
                            runCatching { cr.delete(TvContractCompat.buildWatchNextProgramUri(prev), null, null) }
                        }
                    }
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "Watch Next query failed: ${err.message}")
        }

        val desired = items.take(MAX_WATCH_NEXT)
        val keepIds = HashSet<String>(desired.size)
        for (item in desired) {
            keepIds += item.id
            val program = buildWatchNextProgram(item)
            val existingRowId = existing[item.id]
            runCatching {
                if (existingRowId != null) {
                    val uri = TvContractCompat.buildWatchNextProgramUri(existingRowId)
                    val updated = cr.update(uri, program.toContentValues(), null, null)
                    if (updated <= 0) helper.publishWatchNextProgram(program)
                } else {
                    helper.publishWatchNextProgram(program)
                }
            }.onFailure { err ->
                Log.w(TAG, "Watch Next publish failed for ${item.id}: ${err.message}")
            }
        }

        for ((provId, rowId) in existing) {
            if (provId !in keepIds) {
                runCatching {
                    cr.delete(TvContractCompat.buildWatchNextProgramUri(rowId), null, null)
                }
            }
        }
    }

    private fun buildWatchNextProgram(item: TvHomeItem): WatchNextProgram {
        val builder = WatchNextProgram.Builder()
            .setType(item.type)
            .setWatchNextType(item.watchNextType)
            .setTitle(item.title)
            .setInternalProviderId(item.id)
            .setIntentUri(resolveIntentUri(item))
            .setLastEngagementTimeUtcMillis(
                if (item.updatedMs > 0L) item.updatedMs else System.currentTimeMillis()
            )
        item.description?.takeIf { it.isNotBlank() }?.let(builder::setDescription)
        if (item.season > 0) builder.setSeasonNumber(item.season)
        if (item.episode > 0) builder.setEpisodeNumber(item.episode)
        item.episodeTitle?.takeIf { it.isNotBlank() }?.let(builder::setEpisodeTitle)
        if (item.durationMs > 0L) {
            builder.setDurationMillis(item.durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            if (item.positionMs > 0L) {
                builder.setLastPlaybackPositionMillis(
                    item.positionMs.coerceIn(0L, item.durationMs).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                )
            }
        }
        val wideArt = safeHttpUri(item.backdrop)
        val tallArt = safeHttpUri(item.poster)
        when {
            wideArt != null -> {
                builder.setPosterArtUri(wideArt)
                builder.setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9)
            }
            tallArt != null -> {
                builder.setPosterArtUri(tallArt)
                builder.setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3)
            }
        }
        return builder.build()
    }

    private fun resolveIntentUri(item: TvHomeItem): Uri {
        val explicit = item.intentUri?.trim()?.takeIf { it.isNotEmpty() }
        if (explicit != null) return Uri.parse(explicit)
        return buildMediaUri(item.id)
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

    companion object {
        private const val TAG = "CosmiStreamTvHome"
        private const val HOME_CHANNEL_PROVIDER_ID = "cosmistream_home_channel"
        private const val MAX_WATCH_NEXT = 15
        private const val MAX_CHANNEL_PROGRAMS = 20
    }
}

data class TvHomeItem(
    val id: String,
    val title: String,
    val description: String?,
    val poster: String?,
    val type: Int = TvContractCompat.PreviewPrograms.TYPE_MOVIE,
    val watchNextType: Int = TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE,
    val backdrop: String? = null,
    val season: Int = 0,
    val episode: Int = 0,
    val episodeTitle: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedMs: Long = 0L,
    val intentUri: String? = null
)
