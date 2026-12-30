package app.cosmistream.android

import java.util.Locale

/**
 * Pure (Android-free) logic for CosmiStream's built-in Android fallback file picker:
 * system-picker stub detection (Android TV / minimal AOSP), MIME-to-extension mapping,
 * sorting, search filtering, filename sanitization, and human-readable size formatting.
 */
internal object AndroidFilePickerCore {

    data class FileEntry(
        val name: String,
        val isDirectory: Boolean,
        val sizeBytes: Long,
        val modifiedMs: Long,
        val pathOrUri: String
    )

    private val VIDEO_EXTS = setOf(
        "mp4", "mkv", "webm", "avi", "mov", "m4v", "ts", "m2ts", "flv", "wmv", "mpg", "mpeg", "3gp", "ogv"
    )
    private val IMAGE_EXTS = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif"
    )
    private val SUBTITLE_EXTS = setOf(
        "srt", "ass", "ssa", "vtt", "sub", "smi", "sbv"
    )

    /**
     * Returns true when a resolved Android component is a known "no file picker" stub
     * (e.g. Android TV's `frameworkpackagestubs` DocumentsStub / GetContentStub), which
     * matches OPEN_DOCUMENT / GET_CONTENT intents only to show "You don't have an app that can do this".
     */
    fun isStubPickerComponent(packageName: String?, className: String?): Boolean {
        val pkg = packageName?.lowercase(Locale.ROOT).orEmpty()
        val cls = className?.lowercase(Locale.ROOT).orEmpty()
        if (pkg.isBlank()) return true
        if ("frameworkpackagestubs" in pkg) return true
        if (cls.endsWith("stub") || "documentsstub" in cls || "getcontentstub" in cls || "createdocumentstub" in cls) {
            return true
        }
        return false
    }

    /**
     * Derives useful lowercase file extensions from SAF MIME types.
     * Returns an empty set when the caller only passed generic wildcards.
     */
    fun extensionsForMimeTypes(mimeTypes: Array<String>): Set<String> {
        val out = LinkedHashSet<String>()
        for (raw in mimeTypes) {
            val m = raw.trim().lowercase(Locale.ROOT)
            when {
                m == "audio/flac" || m == "audio/x-flac" || m == "application/x-flac" -> out.add("flac")
                m.startsWith("video/") || m == "application/x-matroska" -> out.addAll(VIDEO_EXTS)
                m.startsWith("image/") -> out.addAll(IMAGE_EXTS)
                m == "application/zip" || m == "application/x-zip-compressed" -> out.add("zip")
                m == "application/json" -> out.add("json")
                m == "text/csv" || m == "text/comma-separated-values" -> out.add("csv")
                m == "audio/x-mpegurl" || m == "application/vnd.apple.mpegurl" -> {
                    out.add("m3u"); out.add("m3u8")
                }
                m == "application/xml" || m == "text/xml" -> out.add("xml")
                m == "application/gzip" || m == "application/x-gzip" -> out.add("gz")
                m == "application/x-subrip" || m == "text/vtt" -> out.addAll(SUBTITLE_EXTS)
            }
        }
        return out
    }

    fun subtitleExtensions(): Set<String> = SUBTITLE_EXTS

    fun extensionOf(name: String): String {
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot >= name.length - 1) return ""
        return name.substring(dot + 1).lowercase(Locale.ROOT)
    }

    fun matchesFilter(
        name: String,
        isDirectory: Boolean,
        extensions: Set<String>,
        filterActive: Boolean,
        query: String,
        showHidden: Boolean
    ): Boolean {
        if (!showHidden && name.startsWith(".")) return false
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isNotEmpty() && !name.lowercase(Locale.ROOT).contains(q)) return false
        if (isDirectory) return true
        if (!filterActive || extensions.isEmpty()) return true
        return extensionOf(name) in extensions
    }

    fun sortEntries(entries: List<FileEntry>): List<FileEntry> =
        entries.sortedWith(
            compareByDescending<FileEntry> { it.isDirectory }
                .thenBy { it.name.lowercase(Locale.ROOT) }
        )

    /** Sanitizes a user-entered filename for Save mode; falls back when invalid. */
    fun sanitizeFileName(raw: String?, fallback: String = "export.json"): String {
        val cleaned = raw.orEmpty()
            .replace('/', '_')
            .replace('\\', '_')
            .replace("\u0000", "")
            .trim()
        if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") return fallback
        return cleaned
    }

    fun formatSize(bytes: Long): String {
        if (bytes < 0) return ""
        if (bytes < 1024) return "$bytes B"
        if (bytes < 1024 * 1024) return AppI18n.num(bytes / 1024.0, 1) + " KB"
        if (bytes < 1024L * 1024 * 1024) return AppI18n.num(bytes / (1024.0 * 1024.0), 1) + " MB"
        return AppI18n.num(bytes / (1024.0 * 1024.0 * 1024.0), 2) + " GB"
    }
}
