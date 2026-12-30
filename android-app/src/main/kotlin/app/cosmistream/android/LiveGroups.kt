package app.cosmistream.android

import java.util.Locale

/** Live TV's group chips: how many channels each M3U group has, by name. */
internal object LiveGroups {
    /** [groups] is every channel's group; a blank one counts as "Live". Big playlists: call off the main thread. */
    fun count(groups: Sequence<String>): LinkedHashMap<String, Int> {
        val counts = HashMap<String, Int>()
        for (g in groups) {
            val name = g.ifBlank { "Live" }
            counts[name] = (counts[name] ?: 0) + 1
        }
        val sorted = LinkedHashMap<String, Int>()
        counts.entries.sortedBy { it.key.lowercase(Locale.ROOT) }.forEach { sorted[it.key] = it.value }
        return sorted
    }
}
