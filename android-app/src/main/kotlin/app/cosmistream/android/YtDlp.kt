package app.cosmistream.android

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File

/**
 * yt-dlp through the GPLv3 youtubedl-android library (bundled Python + yt-dlp + QuickJS, and FFmpeg for merging).
 * Used for downloads of videos the user can watch anyway (official uploads); runs inside the Downloads manager's
 * jobs. All calls block: never on the main thread.
 */
internal object YtDlp {
    @Volatile private var ready = false

    /** True once youtubedl-android's ffmpeg is set up. */
    @Volatile var ffmpegReady = false
        private set

    /** A download choice from the dialog. */
    enum class Choice(val label: String, val audioOnly: Boolean) {
        BEST("Best video", false),
        P1080("1080p", false),
        P720("720p", false),
        P480("480p", false),
        AUDIO_M4A("Audio · M4A (AAC)", true),
        AUDIO_OPUS("Audio · Opus", true),
        AUDIO_MP3("Audio · MP3", true)
    }

    enum class Container(val ext: String) { MKV("mkv"), MP4("mp4") }

    /**
     * yt-dlp arguments for [choice] (pure; tested on the JVM). [subLangs] like "tr,en" picks the embedded subtitles.
     */
    fun optionsFor(choice: Choice, container: Container, embedSubs: Boolean, embedChapters: Boolean, embedThumbnail: Boolean,
                   subLangs: String, ffmpeg: Boolean = true): List<String> {
        val out = ArrayList<String>()
        fun opt(vararg a: String) { out += a }
        if (!ffmpeg) {
            // No ffmpeg: one file with video and audio together (or the original audio), nothing merged, converted
            // or embedded.
            val h = when (choice) { Choice.P1080 -> 1080; Choice.P720 -> 720; Choice.P480 -> 480; else -> 0 }
            if (choice.audioOnly) opt("-f", "ba[ext=m4a]/ba/b") else opt("-f", if (h > 0) "b[height<=$h]/b" else "b")
            return out
        }
        when (choice) {
            Choice.AUDIO_M4A -> opt("-f", "ba[ext=m4a]/ba/b", "-x", "--audio-format", "m4a")
            Choice.AUDIO_OPUS -> opt("-f", "ba[acodec=opus]/ba/b", "-x", "--audio-format", "opus")
            Choice.AUDIO_MP3 -> opt("-f", "ba/b", "-x", "--audio-format", "mp3", "--audio-quality", "0")
            else -> {
                val h = when (choice) { Choice.P1080 -> 1080; Choice.P720 -> 720; Choice.P480 -> 480; else -> 0 }
                val cap = if (h > 0) "[height<=$h]" else ""
                opt("-f", "bv*$cap+ba/b$cap")
                // MP4: prefer H.264 + AAC so the file plays everywhere; MKV takes the best codecs as they are.
                if (container == Container.MP4) opt("-S", "vcodec:h264,acodec:m4a")
                opt("--merge-output-format", container.ext)
                if (embedSubs) opt("--embed-subs", "--sub-langs", subLangs.ifBlank { "en" })
            }
        }
        if (embedChapters) opt("--embed-chapters")
        // Opus files need mutagen for cover art; skip it there.
        if (embedThumbnail && choice != Choice.AUDIO_OPUS) opt("--embed-thumbnail")
        opt("--embed-metadata")
        return out
    }

    fun ensureInit(ctx: Context) = synchronized(KodiRuntime.pythonInitLock) {
        if (ready) return@synchronized
        val app = ctx.applicationContext
        YoutubeDL.getInstance().init(app)
        // youtubedl-android's ffmpeg (reached by reflection, so a build without it still runs: single-file downloads).
        ffmpegReady = runCatching {
            val c = Class.forName("com.yausername.ffmpeg.FFmpeg")
            val inst = c.getMethod("getInstance").invoke(null)
            c.getMethod("init", Context::class.java).invoke(inst, app)
            true
        }.getOrDefault(false)
        ready = true
    }

    fun version(ctx: Context): String? = runCatching { ensureInit(ctx); YoutubeDL.getInstance().version(ctx.applicationContext) }.getOrNull()

    /** Updates the bundled yt-dlp to the latest stable release; returns a message for the user. */
    fun update(ctx: Context): String = try {
        ensureInit(ctx)
        val status = YoutubeDL.getInstance().updateYoutubeDL(ctx.applicationContext, YoutubeDL.UpdateChannel._STABLE)
        val v = YoutubeDL.getInstance().version(ctx.applicationContext)
        when (status) {
            YoutubeDL.UpdateStatus.DONE -> "yt-dlp updated to $v"
            YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "yt-dlp is up to date ($v)"
            else -> "yt-dlp: ${status?.name ?: "unknown"} ($v)"
        }
    } catch (t: Throwable) {
        "Couldn't update yt-dlp: ${t.message ?: t.javaClass.simpleName}"
    }

    /**
     * Downloads [url] into [dir] with [options]; [onProgress] gets (percent 0..100, eta seconds, output line).
     * Returns the finished file. Cancel with [cancel]([processId]); yt-dlp keeps `.part` files, so a later run resumes.
     */
    fun download(ctx: Context, url: String, dir: File, options: List<String>, processId: String, onProgress: (Float, Long, String) -> Unit): File {
        ensureInit(ctx)
        dir.mkdirs()
        val req = YoutubeDLRequest(url)
        req.addOption("--no-playlist")
        req.addOption("--no-mtime")
        req.addOption("--windows-filenames")
        req.addOption("-o", File(dir, "%(title).120B [%(id)s].%(ext)s").path)
        req.addOption("--print", "after_move:filepath")
        req.addCommands(options)
        val resp = YoutubeDL.getInstance().execute(req, processId) { p, eta, line -> onProgress(p, eta, line) }
        val path = resp.out.lineSequence().map { it.trim() }.lastOrNull { it.startsWith("/") && File(it).isFile }
            ?: throw IllegalStateException(resp.err.lineSequence().lastOrNull { it.contains("ERROR") } ?: "yt-dlp finished without a file")
        return File(path)
    }

    /**
     * yt-dlp's `-J` info JSON for [url] (formats with their direct URLs and request headers), for playing video-site
     * pages in the built-in player (WebVideos.resolve). Blocking.
     */
    fun dumpJson(ctx: Context, url: String): String {
        ensureInit(ctx)
        val req = YoutubeDLRequest(url)
        req.addOption("-J")
        req.addOption("--no-playlist")
        req.addOption("--no-warnings")
        val processId = "json-" + System.nanoTime()
        val resp = YoutubeDL.getInstance().execute(req, processId) { _, _, _ -> }
        val out = resp.out.trim()
        if (!out.startsWith("{")) {
            throw IllegalStateException(resp.err.lineSequence().lastOrNull { it.contains("ERROR") } ?: "yt-dlp returned no video info")
        }
        return out
    }

    fun cancel(processId: String) {
        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
    }
}
