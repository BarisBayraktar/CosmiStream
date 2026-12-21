package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONObject

/** A local or linked video opened with "Open file" / "Open with" (persisted under the "recent_files" pref). */
data class RecentFile(
    /** content://, file:// or http(s):// URI as given. */
    val uri: String,
    val name: String,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updated: Long = 0L,
    /** A persistable read grant was taken (Open file); "Open with" grants end with the task. */
    val persisted: Boolean = false
) {
    val percent: Int get() = if (durationMs > 0) (positionMs * 100 / durationMs).toInt().coerceIn(0, 100) else 0

    /** Where to resume: nothing near the start or the end. */
    val resumeMs: Long get() = if (positionMs >= 5_000L && (durationMs <= 0 || positionMs < durationMs - 15_000L)) positionMs else 0L

    fun toJson(): JSONObject = JSONObject()
        .put("uri", uri).put("name", name).put("positionMs", positionMs).put("durationMs", durationMs)
        .put("updated", updated).put("persisted", persisted)

    companion object {
        fun fromJson(o: JSONObject): RecentFile? {
            val uri = o.optString("uri").takeIf { it.isNotBlank() } ?: return null
            return RecentFile(
                uri = uri,
                name = o.optString("name").ifBlank { uri.substringAfterLast('/') },
                positionMs = o.optLong("positionMs", 0L).coerceAtLeast(0L),
                durationMs = o.optLong("durationMs", 0L).coerceAtLeast(0L),
                updated = o.optLong("updated", 0L),
                persisted = o.optBoolean("persisted", false)
            )
        }
    }
}

object RecentFiles {
    const val MAX = 20

    fun decode(raw: String?): List<RecentFile> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(RecentFile::fromJson) }.distinctBy { it.uri }
    }

    fun encode(list: List<RecentFile>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

    /** [entry] first (replacing an entry for the same URI, keeping its grant flag if set), at most [max] entries. */
    fun upsert(list: List<RecentFile>, entry: RecentFile, max: Int = MAX): List<RecentFile> {
        val old = list.firstOrNull { it.uri == entry.uri }
        val merged = if (old != null && old.persisted && !entry.persisted) entry.copy(persisted = true) else entry
        return (listOf(merged) + list.filter { it.uri != entry.uri }).take(max)
    }

    /** Updates the resume position of [uri] (no-op when it isn't listed). */
    fun withProgress(list: List<RecentFile>, uri: String, positionMs: Long, durationMs: Long, now: Long): List<RecentFile> {
        val old = list.firstOrNull { it.uri == uri } ?: return list
        return upsert(list, old.copy(positionMs = positionMs.coerceAtLeast(0L), durationMs = durationMs.coerceAtLeast(0L), updated = now))
    }

    fun remove(list: List<RecentFile>, uri: String): List<RecentFile> = list.filter { it.uri != uri }

    /** URIs dropped by [upsert] / [remove] whose persistable grant should be released. */
    fun dropped(before: List<RecentFile>, after: List<RecentFile>): List<RecentFile> {
        val kept = after.map { it.uri }.toSet()
        return before.filter { it.uri !in kept }
    }
}
