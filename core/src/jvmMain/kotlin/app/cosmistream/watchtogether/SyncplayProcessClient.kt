package app.cosmistream.watchtogether

/**
 * Optional Syncplay adapter.
 *
 * Password: the Syncplay client (1.7.x) only takes the server password from `--password`, its
 * syncplay.ini config file or the GUI prompt; there is no stdin / environment variable / fd option.
 * We therefore still pass `--password` (visible to other local users via /proc/<pid>/cmdline on a
 * multi-user machine). Only use a throw-away room password with this adapter.
 *
 * Media: Syncplay announces the file name of what is playing to everyone in the room (local files
 * by basename, network streams by URL). Network URLs are reduced to scheme://host/path - query
 * string, fragment and userinfo (which commonly carry tokens / API keys / debrid credentials) are
 * removed. Local file paths are passed unchanged so Syncplay can open them; it only shares their
 * basename.
 */
class SyncplayProcessClient(
    private val executable: String = "syncplay"
) : WatchTogetherClient {

    @Volatile
    private var process: Process? = null

    override val running: Boolean
        get() = process?.isAlive == true

    @Synchronized
    override fun join(room: SyncplayRoom, mediaPath: String?) {
        leave()
        val args = buildCommand(executable, room, mediaPath)
        process = ProcessBuilder(args).inheritIO().start()
    }

    @Synchronized
    override fun leave() {
        process?.destroy()
        process = null
    }

    internal companion object {
        fun buildCommand(
            executable: String,
            room: SyncplayRoom,
            mediaPath: String?
        ): List<String> {
            val safeServer = validateArg(room.server, "server")
            val safeRoom = validateArg(room.room, "room")
            val safeUser = validateArg(room.username, "username")
            val args = mutableListOf(
                executable,
                "--host", safeServer,
                "--room", safeRoom,
                "--name", safeUser
            )
            room.password?.takeIf { it.isNotBlank() }?.let { pw ->
                validateNoControlChars(pw, "password")
                args += listOf("--password", pw)
            }
            mediaPath?.takeIf { it.isNotBlank() }?.let { path ->
                validateNoControlChars(path, "mediaPath")
                args += "--"
                args += stripUrlSecrets(path)
            }
            return args
        }

        /** For http(s) URLs: drop userinfo, query and fragment. Other values are returned unchanged. */
        fun stripUrlSecrets(mediaPath: String): String {
            val lower = mediaPath.trim().lowercase()
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) return mediaPath
            return runCatching {
                val u = java.net.URI(mediaPath.trim())
                java.net.URI(u.scheme, null, u.host, u.port, u.path, null, null).toString()
            }.getOrElse {
                mediaPath.trim().substringBefore('#').substringBefore('?')
                    .replace(Regex("^(https?://)[^/@]*@", RegexOption.IGNORE_CASE), "$1")
            }
        }

        /**
         * The name to announce to a Syncplay room for [mediaPath]: the last path segment only
         * (URL-decoded), without directories, query string or fragment. For native protocol clients.
         */
        fun syncplayFilename(mediaPath: String): String {
            val noQuery = mediaPath.trim().substringBefore('#').substringBefore('?')
            val last = noQuery.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
            val decoded = runCatching {
                java.net.URLDecoder.decode(last.replace("+", "%2B"), java.nio.charset.StandardCharsets.UTF_8)
            }.getOrDefault(last)
            return decoded.filterNot { it == '\r' || it == '\n' || it == '\u0000' }.ifBlank { "stream" }
        }

        private fun validateArg(value: String, field: String): String {
            val trimmed = value.trim()
            require(trimmed.isNotEmpty()) { "Syncplay $field must not be blank" }
            validateNoControlChars(trimmed, field)
            require(!trimmed.startsWith("-")) { "Syncplay $field must not start with '-'" }
            return trimmed
        }

        private fun validateNoControlChars(value: String, field: String) {
            require(value.none { it == '\r' || it == '\n' || it == '\u0000' }) {
                "Syncplay $field contains illegal control characters"
            }
        }
    }
}
