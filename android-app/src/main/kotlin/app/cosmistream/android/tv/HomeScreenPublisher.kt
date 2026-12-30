package app.cosmistream.android.tv

import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.res.ResourcesCompat
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import app.cosmistream.android.R

/**
 * Publishes and synchronizes:
 *  1) Android TV launcher "Play Next" ("Sıradakine geç") row via [TvContractCompat.WatchNextPrograms]
 *  2) Android TV launcher Home Screen channels (Popular Movies, Popular Series, Library - Movies,
 *     Library - Series, Live TV) via [PreviewChannelHelper]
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
     * Synchronizes multiple Android TV Home Screen channels (e.g. Popular Movies, Popular Series,
     * Library - Movies, Library - Series, Live TV). Updates existing channels in place by
     * [TvChannelSpec.providerId], removes legacy channels no longer in [specs], and changes only the preview
     * programs that differ (matched by their internal provider id), in one batch.
     *
     * Must be called off the main thread.
     */
    fun syncChannels(specs: List<TvChannelSpec>) {
        if (!isTvHomeSupported() || specs.isEmpty()) return
        val cr = appContext.contentResolver ?: return
        val existingChannels = runCatching { helper.allChannels }.getOrNull().orEmpty()
        // Writing to the launcher is slow on TV boxes and it redraws on each change, so not when exactly this was
        // published before, in this run of the app or an earlier one. The channels are still looked up: the launcher's
        // data can be cleared under the app.
        val saved = appContext.getSharedPreferences(STATE_FILE, Context.MODE_PRIVATE)
        val style = app.cosmistream.android.AppIcons.shownStyle(appContext)
        val fingerprint = fingerprint(specs, "${app.cosmistream.android.BuildConfig.VERSION_CODE}|${style.iconRes}|${style.bannerRes}")
        val present = existingChannels.map { it.internalProviderId }
        if (fingerprint == saved.getString(KEY_PUBLISHED, null) && specs.all { it.items.isEmpty() || it.providerId in present }) return
        saved.edit().remove(KEY_PUBLISHED).apply()
        var complete = true
        val byProvider = LinkedHashMap<String, PreviewChannel>()
        val wantedIds = specs.map { it.providerId }.toSet()

        for (ch in existingChannels) {
            val pid = ch.internalProviderId
            if (pid != null && pid in wantedIds) {
                val prev = byProvider.put(pid, ch)
                if (prev != null) {
                    runCatching { helper.deletePreviewChannel(prev.id) }
                }
            } else if (pid == LEGACY_HOME_CHANNEL_ID) {
                // Clean up the old single channel from v0.3.8 when upgrading to the 5 categorized channels.
                runCatching { helper.deletePreviewChannel(ch.id) }
            }
        }

        val logo = channelLogo()
        if (logo == null) {
            // PreviewChannelHelper.publishChannel rolls the channel back (IOException) when it has no logo.
            Log.w(TAG, "No channel logo; launcher channels not published")
            return
        }

        // Every programme of ours, asked once (the provider only shows an app its own).
        val rows = HashMap<Long, MutableList<ProgramRow>>()
        val programsRead = runCatching {
            val proj = arrayOf(
                TvContractCompat.PreviewPrograms._ID,
                TvContractCompat.PreviewPrograms.COLUMN_CHANNEL_ID,
                TvContractCompat.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID,
                TvContractCompat.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_FLAG1
            )
            cr.query(TvContractCompat.PreviewPrograms.CONTENT_URI, proj, null, null, null)!!.use { c ->
                while (c.moveToNext()) {
                    rows.getOrPut(c.getLong(1)) { ArrayList() } += ProgramRow(c.getLong(0), c.getString(2), c.getInt(3))
                }
            }
        }.onFailure { Log.w(TAG, "Preview program query failed: ${it.message}") }.isSuccess
        if (!programsRead) return

        val ops = ArrayList<ContentProviderOperation>()
        for (spec in specs) {
            // Nothing to show (an empty Library, no upcoming releases): the launcher would draw the channel as a big
            // blank card with the app logo, so it isn't published, and a published one is removed until it has items.
            if (spec.items.isEmpty()) {
                byProvider[spec.providerId]?.let { runCatching { helper.deletePreviewChannel(it.id) } }
                continue
            }
            val channelBuilder = PreviewChannel.Builder()
                .setDisplayName(spec.displayName)
                .setDescription(spec.description)
                .setAppLinkIntentUri(ownApp(Uri.parse(spec.appLinkUri)))
                .setInternalProviderId(spec.providerId)
                .setLogo(logo)
            val channel = channelBuilder.build()

            val existing = byProvider[spec.providerId]
            // The channel itself (with its logo bitmap) is only rewritten when it says something else.
            val channelKey = "channel." + spec.providerId
            val channelState = "${spec.displayName}|${spec.description}|${spec.appLinkUri}|${style.iconRes}|${app.cosmistream.android.BuildConfig.VERSION_CODE}"
            val channelId = if (existing != null) {
                if (saved.getString(channelKey, null) != channelState) {
                    runCatching { helper.updatePreviewChannel(existing.id, channel) }
                        .onSuccess { saved.edit().putString(channelKey, channelState).apply() }
                        .onFailure { complete = false }
                }
                if (spec.isDefault && !existing.isBrowsable) {
                    runCatching { TvContractCompat.requestChannelBrowsable(appContext, existing.id) }
                }
                existing.id
            } else {
                val created = runCatching {
                    if (spec.isDefault) helper.publishDefaultChannel(channel)
                    else helper.publishChannel(channel)
                }.onFailure { err ->
                    Log.w(TAG, "Channel publish failed for ${spec.providerId}: ${err.message}")
                }.getOrDefault(-1L)
                if (created > 0L) {
                    saved.edit().putString(channelKey, channelState).apply()
                    runCatching { TvContractCompat.requestChannelBrowsable(appContext, created) }
                }
                created
            }

            if (channelId <= 0L) {
                complete = false
                continue
            }

            val desired = spec.items.take(MAX_CHANNEL_PROGRAMS).distinctBy { it.id }
            val programs = desired.mapIndexed { idx, item -> programValues(spec, channelId, item, desired.size - idx) }
            val diff = diffPrograms(rows[channelId].orEmpty(),
                desired.mapIndexed { idx, item -> item.id to programs[idx].getAsInteger(TvContractCompat.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_FLAG1) })
            for (rowId in diff.deletes) {
                ops += ContentProviderOperation.newDelete(TvContractCompat.buildPreviewProgramUri(rowId)).build()
            }
            for ((rowId, idx) in diff.updates) {
                val values = ContentValues(programs[idx])
                values.remove(TvContractCompat.PreviewPrograms.COLUMN_CHANNEL_ID)
                // What the item no longer has must not stay from before.
                for (column in OPTIONAL_COLUMNS) if (!values.containsKey(column)) values.putNull(column)
                ops += ContentProviderOperation.newUpdate(TvContractCompat.buildPreviewProgramUri(rowId)).withValues(values).build()
            }
            for (idx in diff.inserts) {
                ops += ContentProviderOperation.newInsert(TvContractCompat.PreviewPrograms.CONTENT_URI).withValues(programs[idx]).build()
            }
        }
        if (ops.isNotEmpty()) {
            runCatching { cr.applyBatch(TvContractCompat.AUTHORITY, ops) }.onFailure { err ->
                complete = false
                Log.w(TAG, "Preview programs not written: ${err.message}")
            }
        }
        if (complete) saved.edit().putString(KEY_PUBLISHED, fingerprint).apply()
    }

    /** A programme's columns; its own hash goes in the first provider flag, so an unchanged one is left alone. */
    private fun programValues(spec: TvChannelSpec, channelId: Long, item: TvHomeItem, weight: Int): ContentValues {
        val builder = PreviewProgram.Builder()
            .setChannelId(channelId)
            .setType(item.type)
            .setTitle(item.title)
            .setInternalProviderId(item.id)
            .setWeight(weight)
            .setIntentUri(resolveIntentUri(item))
        item.description?.takeIf { it.isNotBlank() }?.let(builder::setDescription)
        // Live channels: the launcher plays the stream itself, muted, while the tile is focused.
        if (item.live) builder.setLive(true)
        safeHttpUri(item.previewVideo)?.let(builder::setPreviewVideoUri)
        val posterUri = safeHttpUri(item.poster)
        val wideUri = safeHttpUri(item.backdrop)
        fun art(uri: Uri, ratio: Int) {
            builder.setPosterArtUri(uri)
            builder.setPosterArtAspectRatio(ratio)
        }
        val wide = TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9
        val tall = TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3
        if (spec.preferWideArt) {
            // No logo (the built-in test channel, many M3U entries): the app's TV banner, not a blank grey tile.
            art(wideUri ?: posterUri ?: bannerUri(), wide)
        } else {
            if (posterUri != null) art(posterUri, tall) else if (wideUri != null) art(wideUri, wide)
        }
        val values = builder.build().toContentValues()
        values.put(TvContractCompat.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_FLAG1,
            values.keySet().sorted().joinToString("\u0001") { "$it=${values.get(it)}" }.hashCode())
        return values
    }

    /**
     * The app icon as a bitmap for the channel logo. R.mipmap.ic_launcher is an <adaptive-icon> on API 26+, which
     * BitmapFactory cannot decode (it returns null), so the drawable is drawn onto a bitmap instead.
     */
    private fun channelLogo(): Bitmap? = runCatching {
        // The launcher icon the user picked (Settings → Themes → App icon), so channels match the app tile.
        val icon = app.cosmistream.android.AppIcons.shownStyle(appContext).iconRes
        BitmapFactory.decodeResource(appContext.resources, icon)
            ?: ResourcesCompat.getDrawable(appContext.resources, icon, appContext.theme)?.let { d ->
                Bitmap.createBitmap(LOGO_SIZE, LOGO_SIZE, Bitmap.Config.ARGB_8888).also { bmp ->
                    d.setBounds(0, 0, LOGO_SIZE, LOGO_SIZE)
                    d.draw(Canvas(bmp))
                }
            }
    }.getOrNull()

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
        // Rows the user removed in the launcher (kept by the system, not shown): row id -> when last engaged with.
        val removed = HashMap<Long, Long>()
        runCatching {
            val proj = arrayOf(
                TvContractCompat.WatchNextPrograms._ID,
                TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
                TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE,
                TvContractCompat.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS
            )
            cr.query(TvContractCompat.WatchNextPrograms.CONTENT_URI, proj, null, null, null)?.use { c ->
                val idIdx = c.getColumnIndex(TvContractCompat.WatchNextPrograms._ID)
                val provIdx = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID)
                val browsableIdx = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE)
                val engagedIdx = c.getColumnIndex(TvContractCompat.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS)
                while (c.moveToNext()) {
                    if (idIdx < 0 || provIdx < 0) continue
                    val rowId = c.getLong(idIdx)
                    if (browsableIdx >= 0 && !c.isNull(browsableIdx) && c.getInt(browsableIdx) == 0) {
                        removed[rowId] = if (engagedIdx >= 0) c.getLong(engagedIdx) else 0L
                    }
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
            var existingRowId = existing[item.id]
            val removedAt = existingRowId?.let { removed[it] }
            // Removed in the launcher stays removed until the title is watched again; then it needs a new row.
            if (removedAt != null && item.updatedMs <= removedAt) continue
            runCatching {
                if (removedAt != null) {
                    cr.delete(TvContractCompat.buildWatchNextProgramUri(existingRowId!!), null, null)
                    existingRowId = null
                }
                val rowId = existingRowId
                if (rowId != null) {
                    val uri = TvContractCompat.buildWatchNextProgramUri(rowId)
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
        return ownApp(if (explicit != null) Uri.parse(explicit) else buildMediaUri(item.id))
    }

    /**
     * A cosmistream:// link as an intent: URI for this package ("intent://home#Intent;scheme=cosmistream;
     * package=app.cosmistream.android.tv;…"): the launcher parses it with Intent.parseUri, so a tile opens the app
     * that published it. Both CosmiStream and CosmiStream TV handle cosmistream:// and may be installed together;
     * a bare link would ask which app to use, or open the other one.
     */
    private fun ownApp(uri: Uri): Uri {
        if (!uri.scheme.equals("cosmistream", ignoreCase = true)) return uri
        return runCatching {
            Uri.parse(Intent(Intent.ACTION_VIEW, uri).setPackage(appContext.packageName).toUri(Intent.URI_INTENT_SCHEME))
        }.getOrDefault(uri)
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

    /** The app's TV banner as a resource URI the launcher can load (tile art when a program has none). */
    private fun bannerUri(): Uri = Uri.Builder()
        .scheme(android.content.ContentResolver.SCHEME_ANDROID_RESOURCE)
        .authority(appContext.packageName)
        .appendPath("drawable")
        .appendPath(appContext.resources.getResourceEntryName(app.cosmistream.android.AppIcons.shownStyle(appContext).bannerRes))
        .build()

    private fun safeHttpUri(raw: String?): Uri? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val uri = Uri.parse(trimmed)
        val scheme = uri.scheme?.lowercase()
        return if (scheme == "http" || scheme == "https") uri else null
    }

    companion object {
        private const val TAG = "CosmiStreamTvHome"
        private const val LEGACY_HOME_CHANNEL_ID = "cosmistream_home_channel"
        private const val MAX_WATCH_NEXT = 15
        private const val MAX_CHANNEL_PROGRAMS = 20
        private const val LOGO_SIZE = 256
        private const val STATE_FILE = "cosmistream_tv_home"
        private const val KEY_PUBLISHED = "published"
        private val OPTIONAL_COLUMNS = listOf(
            TvContractCompat.PreviewPrograms.COLUMN_SHORT_DESCRIPTION,
            TvContractCompat.PreviewPrograms.COLUMN_POSTER_ART_URI,
            TvContractCompat.PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO,
            TvContractCompat.PreviewPrograms.COLUMN_PREVIEW_VIDEO_URI,
            TvContractCompat.PreviewPrograms.COLUMN_LIVE
        )
    }
}

internal data class ProgramRow(val rowId: Long, val providerId: String?, val hash: Int)

/** [inserts] and [updates] name desired items by their place; [deletes] and [updates] name rows. */
internal data class ProgramDiff(val inserts: List<Int>, val updates: List<Pair<Long, Int>>, val deletes: List<Long>)

/** What turns a channel's [existing] programmes into [desired] (provider id to content hash). */
internal fun diffPrograms(existing: List<ProgramRow>, desired: List<Pair<String, Int>>): ProgramDiff {
    val byId = HashMap<String, ProgramRow>()
    val deletes = ArrayList<Long>()
    for (row in existing) {
        // Rows without an id, and second copies of one, go.
        if (row.providerId == null || byId.put(row.providerId, row) != null) deletes += row.rowId
    }
    val inserts = ArrayList<Int>()
    val updates = ArrayList<Pair<Long, Int>>()
    desired.forEachIndexed { i, (id, hash) ->
        val row = byId.remove(id)
        if (row == null) inserts += i else if (row.hash != hash) updates += row.rowId to i
    }
    // A duplicate replaced in [byId] is already in [deletes]; what is left wasn't wanted.
    deletes += byId.values.map { it.rowId }
    return ProgramDiff(inserts, updates, deletes)
}

/** A digest of everything that would be published, kept across runs. */
internal fun fingerprint(specs: List<TvChannelSpec>, extra: String): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    digest.update(extra.toByteArray())
    for (spec in specs) digest.update(spec.toString().toByteArray())
    return digest.digest().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
}

data class TvChannelSpec(
    val providerId: String,
    val displayName: String,
    val description: String,
    val appLinkUri: String,
    val isDefault: Boolean = false,
    val preferWideArt: Boolean = false,
    val items: List<TvHomeItem>
)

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
    val intentUri: String? = null,
    /** A stream the launcher plays muted while the tile is focused (live channels). */
    val previewVideo: String? = null,
    val live: Boolean = false
)
