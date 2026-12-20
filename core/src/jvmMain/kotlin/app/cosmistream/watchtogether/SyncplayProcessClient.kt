package app.cosmistream.watchtogether

/**
 * Optional Syncplay adapter.
 * Note: Syncplay's CLI only accepts room/server password via command-line option when invoked
 * directly; avoid using sensitive shared passwords on multi-user systems.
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
                args += path
            }
            return args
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
