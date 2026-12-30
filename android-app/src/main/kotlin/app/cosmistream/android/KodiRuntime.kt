package app.cosmistream.android

import android.content.Context
import app.cosmistream.android.cs.KodiProtocol
import app.cosmistream.android.cs.KodiSandbox
import com.yausername.youtubedl_android.YoutubeDL
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * In-app Kodi repository installer and Python 3 plugin runtime for Android & Android TV.
 * Uses the Python 3 binary already bundled by `youtubedl-android` (`libpython.so` in
 * `nativeLibraryDir` + stdlib in `noBackupFilesDir/youtubedl-android/packages/python`) to run
 * Kodi video/audio plugins inside CosmiStream with an embedded `xbmc`/`xbmcgui`/`xbmcplugin`/
 * `xbmcaddon`/`xbmcvfs` shim, auto-resolving `script.module.*` dependencies and playing resolved
 * streams directly in CosmiStream's built-in mpv player.
 */
internal object KodiRuntime {
    private const val MAX_XML_BYTES = 16 * 1024 * 1024
    private const val MAX_ZIP_BYTES = 64L * 1024 * 1024
    private const val MAX_RESULTS_BYTES = 8 * 1024 * 1024
    /** Marks a run's processes (children inherit it), so they can all be found and killed. */
    private const val RUN_MARK = "COSMI_RUN"
    /** The only parts of the app's environment an add-on gets. */
    private val SYSTEM_ENV = listOf("PATH", "ANDROID_ROOT", "ANDROID_DATA", "ANDROID_ART_ROOT", "ANDROID_I18N_ROOT", "ANDROID_TZDATA_ROOT")
    private const val RUN_TIMEOUT_SEC = 35L
    private const val MENU_CACHE_TTL_MS = 10L * 60 * 1000
    private const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val ADDON_BLOCK_RE = Regex("""<addon\s+([^>]+)>(.*?)</addon>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val XML_ATTR_RE = Regex("""([a-zA-Z0-9_-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
    private val DIR_BLOCK_RE = Regex("""<dir([^>]*)>(.*?)</dir>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val INFO_RE = Regex("""<info[^>]*>\s*(https?://[^<\s]+)\s*</info>""", RegexOption.IGNORE_CASE)
    private val DATADIR_RE = Regex("""<datadir[^>]*>\s*(https?://[^<\s]+)\s*</datadir>""", RegexOption.IGNORE_CASE)
    private val PROVIDES_RE = Regex("""<provides>(.*?)</provides>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val SUMMARY_EN_RE = Regex("""<summary[^>]*lang=["']en[^"']*["'][^>]*>(.*?)</summary>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val SUMMARY_ANY_RE = Regex("""<summary[^>]*>(.*?)</summary>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val DESC_EN_RE = Regex("""<description[^>]*lang=["']en[^"']*["'][^>]*>(.*?)</description>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val DESC_ANY_RE = Regex("""<description[^>]*>(.*?)</description>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ICON_RE = Regex("""<icon>(.*?)</icon>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val IMPORT_RE = Regex("""<import\s+([^>]+)/?>""", RegexOption.IGNORE_CASE)
    private val EXT_TAG_RE = Regex("""<extension\s+([^>]+)>""", RegexOption.IGNORE_CASE)
    private val KODI_TAG_RE = Regex("""\[(?:/?(?:COLOR|B|I|UPPERCASE|LOWERCASE|LIGHT|CR)(?:\s+[^\]]*)?)]""", RegexOption.IGNORE_CASE)

    data class RepoAddon(
        val id: String,
        val name: String,
        val version: String,
        val provider: String,
        val description: String,
        val iconUrl: String,
        val zipUrl: String,
        val provides: List<String>,
        val requires: List<String>,
        val isVideo: Boolean
    ) {
        val isUserFacing: Boolean
            get() {
                val l = id.lowercase(Locale.ROOT)
                return isVideo || l.startsWith("plugin.") || (l.startsWith("script.") && !l.startsWith("script.module."))
            }
    }

    data class PluginItem(
        val label: String,
        val label2: String = "",
        val url: String = "",
        val folder: Boolean = false,
        val playable: Boolean = false,
        val thumb: String = "",
        val fanart: String = "",
        val plot: String = "",
        val year: String = "",
        val mediaType: String = "",
        val subtitles: List<String> = emptyList(),
        val streamHeaders: String = ""
    ) {
        val isDirectStream: Boolean
            get() {
                val l = url.lowercase(Locale.ROOT)
                return l.startsWith("http://") || l.startsWith("https://") || l.startsWith("//")
                    || l.startsWith("rtmp://") || l.startsWith("rtsp://") || l.startsWith("udp://") || l.startsWith("magnet:")
            }
    }

    data class RunResult(
        val items: List<PluginItem> = emptyList(),
        val resolved: PluginItem? = null,
        val redirectUrl: String = "",
        val inputHeading: String = "",
        val inputDefault: String = "",
        val selectHeading: String = "",
        val selectOptions: List<String> = emptyList(),
        val notices: List<String> = emptyList(),
        val error: String = "",
        val stderrLog: String = ""
    )

    data class StreamTarget(
        val url: String,
        val label: String,
        val extras: StreamExtras
    )

    data class DiscoveredStream(
        val addonId: String,
        val addonName: String,
        val title: String,
        val details: String,
        val item: PluginItem
    )

    private data class CachedMenu(val atMs: Long, val items: List<PluginItem>)
    private val menuCache = ConcurrentHashMap<String, CachedMenu>()
    private val lastSearchNoticeMap = ConcurrentHashMap<String, String>()
    internal val pythonInitLock = Any()
    private val extractLock = Any()

    private class Run(val process: Process, val mark: String)

    private var activeProxy: Run? = null

    @Synchronized
    fun stopActiveProxy() {
        activeProxy?.let { kill(it) }
        activeProxy = null
        replaceSandboxProxy(null)
    }

    @Synchronized
    private fun replaceActiveProxy(run: Run) {
        activeProxy?.let { kill(it) }
        activeProxy = run
    }

    /** Kills the add-on's process and everything it started, including what outlived it. */
    private fun kill(run: Run) {
        repeat(2) { // a second look catches a child forked during the first
            runCatching {
                runProcesses(File("/proc"), run.mark, android.os.Process.myPid()).forEach { android.os.Process.killProcess(it) }
            }
            runCatching { run.process.destroyForcibly() }
        }
    }

    /** Pids of the run [mark]: processes carrying it in their environment, and their children (never [self]). */
    internal fun runProcesses(procRoot: File, mark: String, self: Int): List<Int> {
        val needle = "$RUN_MARK=$mark\u0000"
        val parents = HashMap<Int, Int>()
        val found = LinkedHashSet<Int>()
        for (name in procRoot.list().orEmpty()) {
            val pid = name.toIntOrNull() ?: continue
            if (pid == self) continue
            // "pid (name) state ppid …": the name may hold spaces and parentheses.
            runCatching { File(procRoot, "$name/stat").readText().substringAfterLast(')').trim().split(' ')[1].toInt() }
                .getOrNull()?.let { parents[pid] = it }
            val env = runCatching { File(procRoot, "$name/environ").readBytes().toString(Charsets.ISO_8859_1) }.getOrNull() ?: continue
            if (env.startsWith(needle) || "\u0000$needle" in env) found += pid
        }
        do {
            val more = parents.filter { (pid, parent) -> parent in found && pid !in found }.keys
            found += more
        } while (more.isNotEmpty())
        return found.toList()
    }

    fun lastSearchNotice(addonId: String?): String =
        if (addonId == null) "" else lastSearchNoticeMap[addonId].orEmpty()

    fun runtimeRoot(ctx: Context): File = File(ctx.applicationContext.filesDir, "kodi-runtime")

    /** Result files (they hold resolved links) a killed run left behind; a run's own are deleted as it ends. */
    fun dropLeftoverResults(ctx: Context) {
        val old = System.currentTimeMillis() - 10 * 60_000L
        File(ctx.cacheDir, "kodi-tmp").listFiles()?.forEach { addon ->
            addon.listFiles { f -> f.name.startsWith("cosmi-kodi-") && f.lastModified() < old }?.forEach { it.delete() }
        }
    }
    fun addonsDir(ctx: Context): File = File(runtimeRoot(ctx), "addons")
    fun shimDir(ctx: Context): File = File(runtimeRoot(ctx), "shim")

    fun stripKodiTags(s: String?): String {
        if (s.isNullOrEmpty()) return ""
        return KODI_TAG_RE.replace(s, "").replace(Regex("\\s+"), " ").trim()
    }

    fun normalizePluginUrl(rawUrl: String?, addonId: String): String {
        if (rawUrl.isNullOrBlank()) return "plugin://$addonId/"
        val u = rawUrl.trim()
        val l = u.lowercase(Locale.ROOT)
        if (l.startsWith("plugin://") || l.startsWith("http://") || l.startsWith("https://")
            || l.startsWith("rtmp://") || l.startsWith("rtsp://") || l.startsWith("udp://") || l.startsWith("magnet:")
        ) return u
        if (u.startsWith("?")) return "plugin://$addonId/$u"
        val q = u.indexOf('?')
        if (q >= 0) return "plugin://$addonId/${u.substring(q)}"
        return u
    }

    /** Resolves the highest `minversion` (Python 3) repo info & datadir URLs from an uploaded repo ZIP. */
    fun resolveRepoUrls(repo: KodiZipAddon): Pair<String, String> {
        var bestInfo = repo.repoInfoUrl
        var bestData = repo.repoDatadirUrl
        if (repo.zipPath.isNotBlank()) {
            val zp = File(repo.zipPath)
            if (zp.isFile) {
                runCatching {
                    val xml = readAddonXmlFromZip(zp)
                    if (!xml.isNullOrBlank()) {
                        var bestRank = -1
                        for (dm in DIR_BLOCK_RE.scan(xml)) {
                            val dAttrs = parseAttrs(dm.groupValues[1])
                            val rank = parseMinVersionRank(dAttrs["minversion"])
                            val info = firstGroup(dm.groupValues[2], INFO_RE)
                            val data = firstGroup(dm.groupValues[2], DATADIR_RE)
                            if (info.isNotEmpty() && rank >= bestRank) {
                                bestRank = rank
                                bestInfo = info
                                if (data.isNotEmpty()) bestData = if (data.endsWith("/")) data else "$data/"
                            }
                        }
                    }
                }
            }
        }
        if (bestData.isNotBlank() && !bestData.endsWith("/")) bestData = "$bestData/"
        return bestInfo to bestData
    }

    fun fetchRepoAddons(repo: KodiZipAddon): List<RepoAddon> {
        val (infoUrl, rawDataUrl) = resolveRepoUrls(repo)
        if (infoUrl.isBlank()) throw IOException("Repository ${repo.name} has no addons.xml URL.")
        val dataUrl = rawDataUrl.ifBlank {
            val slash = infoUrl.lastIndexOf('/')
            if (slash > 0) infoUrl.substring(0, slash + 1) else AddonMarketplace.KODI_MIRROR_BASE
        }
        val xml = fetchXmlMaybeGzip(infoUrl)
        return parseAddonsXml(xml, dataUrl)
    }

    fun parseAddonsXml(xml: String?, datadirBase: String): List<RepoAddon> {
        if (xml.isNullOrBlank()) return emptyList()
        val base = if (datadirBase.endsWith("/")) datadirBase else "$datadirBase/"
        val out = ArrayList<RepoAddon>()
        // One Matcher over the whole catalog, not Regex.findAll: on Android, findAll's matcher.find(from) resets the
        // ICU matcher, which copies the entire input to native memory for every <addon> block. The official Kodi
        // addons.xml has thousands of them (several MB), so that was tens of GB of native churn per parse, enough to
        // get the app killed on TV boxes.
        val m = ADDON_BLOCK_RE.toPattern().matcher(xml)
        while (m.find()) {
            val attrs = parseAttrs(m.group(1))
            val id = clean(attrs["id"])
            if (id.isEmpty()) continue
            val name = stripKodiTags(clean(attrs["name"])).ifEmpty { id }
            val ver = clean(attrs["version"])
            val prov = clean(attrs["provider-name"])
            val body = m.group(2) ?: ""
            val desc = stripKodiTags(firstGroup(body, DESC_EN_RE, SUMMARY_EN_RE, DESC_ANY_RE, SUMMARY_ANY_RE))
            val iconRel = firstGroup(body, ICON_RE)
            val iconUrl = if (iconRel.isEmpty()) "" else "$base$id/${iconRel.trimStart('/')}"
            val provides = firstGroup(body, PROVIDES_RE).lowercase(Locale.ROOT)
                .split(Regex("\\s+")).filter { it.isNotBlank() }.distinct()
            val isVideo = id.lowercase(Locale.ROOT).startsWith("plugin.video.") || "video" in provides
            val requires = parseRequires(body)
            val zipUrl = if (ver.isEmpty()) "" else "$base$id/$id-$ver.zip"
            out += RepoAddon(id, name, ver, prov, desc, iconUrl, zipUrl, provides, requires, isVideo)
        }
        out.sortWith(compareBy<RepoAddon> { !it.isVideo }.thenBy { it.name.lowercase(Locale.ROOT) })
        return out
    }

    fun installFromRepo(
        ctx: Context,
        target: RepoAddon,
        repoCatalog: List<RepoAddon>,
        onStatus: ((String) -> Unit)? = null
    ): KodiZipAddon {
        if (target.zipUrl.isBlank()) throw IOException("No ZIP download URL found for ${target.name}")
        onStatus?.invoke("Downloading ${target.name}…")
        val installed = downloadAndImportZip(ctx, target.zipUrl, target.id)
        onStatus?.invoke("Extracting ${installed.name}…")
        val addonDir = extractZipToRuntime(ctx, File(installed.zipPath), installed.id)
        resolveDependencies(ctx, addonDir, repoCatalog, mutableSetOf(installed.id.lowercase(Locale.ROOT)), onStatus)
        return installed
    }

    fun installFromZipUrl(
        ctx: Context,
        zipUrl: String,
        fallbackId: String,
        onStatus: ((String) -> Unit)? = null
    ): KodiZipAddon {
        onStatus?.invoke("Downloading add-on ZIP…")
        val installed = downloadAndImportZip(ctx, zipUrl, fallbackId)
        onStatus?.invoke("Extracting ${installed.name}…")
        val addonDir = extractZipToRuntime(ctx, File(installed.zipPath), installed.id)
        resolveDependencies(ctx, addonDir, emptyList(), mutableSetOf(installed.id.lowercase(Locale.ROOT)), onStatus)
        return installed
    }

    /** Add-ons whose dependencies were resolved in this process (every details screen used to redo it). */
    private val depsResolved = java.util.Collections.synchronizedSet(HashSet<String>())

    /** The official Kodi catalog (null: couldn't be fetched) and the installed repositories', for dependency lookups. */
    @Volatile private var officialDepsCache: Pair<Long, List<RepoAddon>?>? = null
    @Volatile private var repoDepsCache: Pair<Long, List<RepoAddon>>? = null
    private const val DEPS_TTL_MS = 6 * 60 * 60 * 1000L
    private const val DEPS_RETRY_MS = 10L * 60 * 1000

    fun ensureExtracted(ctx: Context, addon: KodiZipAddon, onStatus: ((String) -> Unit)? = null): File = synchronized(extractLock) {
        if (!KodiZipAddons.isValidAddonId(addon.id)) throw IOException("Invalid addon id: ${addon.id}")
        var addonDir = File(addonsDir(ctx), addon.id)
        if (!File(addonDir, "addon.xml").isFile) {
            val zp = File(addon.zipPath)
            if (addon.zipPath.isBlank() || !zp.isFile) {
                throw IOException("Uploaded ZIP for ${addon.name} is missing.")
            }
            onStatus?.invoke("Preparing ${addon.name}…")
            addonDir = extractZipToRuntime(ctx, zp, addon.id)
            depsResolved.remove(addon.id.lowercase(Locale.ROOT)) // freshly extracted: check its dependencies again
        }
        // Once per add-on and process: a dependency that can't be found was otherwise looked up (downloading and
        // parsing the whole official catalog) on every details screen.
        if (depsResolved.add(addon.id.lowercase(Locale.ROOT))) {
            if (!resolveDependencies(ctx, addonDir, emptyList(), mutableSetOf(addon.id.lowercase(Locale.ROOT)), onStatus)) {
                depsResolved.remove(addon.id.lowercase(Locale.ROOT))
            }
        }
        adoptModules(ctx)
        return@synchronized addonDir
    }

    /**
     * Add-ons used to get the app's files folder as their home. Moves what is certainly this add-on's (named after
     * its full id) into its own home, once; everything else stays where it is and no other add-on sees it.
     */
    internal fun migrateHome(oldHome: File, newHome: File, addonId: String, otherIds: Collection<String>) {
        val marker = File(newHome, ".cosmi-migrated")
        if (marker.exists()) return
        newHome.mkdirs()
        // Ids without this shape could name the app's own folders.
        if (listOf("plugin.", "script.", "service.", "repository.").any { addonId.startsWith(it) }) {
            fun isNamedFor(name: String, id: String) =
                name == id || (name.startsWith(id) && name[id.length] in "._-")
            val longer = otherIds.filter { it != addonId && it.startsWith(addonId) }
            for (sub in listOf("", ".cache", ".config", ".local/share", ".kodi/userdata/addon_data")) {
                val from = if (sub.isEmpty()) oldHome else KodiProtocol.confine(oldHome, sub) ?: continue
                for (f in from.listFiles().orEmpty()) {
                    val name = f.name.removePrefix(".")
                    if (!isNamedFor(name, addonId) || longer.any { isNamedFor(name, it) }) continue
                    if (Files.isSymbolicLink(f.toPath())) continue
                    val to = File(newHome, if (sub.isEmpty()) f.name else "$sub/${f.name}")
                    if (to.exists()) continue
                    to.parentFile?.mkdirs()
                    runCatching { Files.move(f.toPath(), to.toPath()) }
                }
            }
        }
        marker.writeText("")
    }

    /** "unknown", "isolated" or "unavailable: …": whether add-ons run in their own process on this device. */
    fun isolationState(): String = KodiSandbox.state

    /** Executes a Kodi Python plugin URL using Android's bundled Python 3 (`youtubedl-android`). */
    fun runPlugin(
        ctx: Context,
        addonId: String,
        pluginUrl: String?,
        searchQuery: String? = null,
        selectIndex: Int? = null
    ): RunResult {
        val app = ctx.applicationContext
        return try {
            if (!KodiZipAddons.isValidAddonId(addonId)) {
                return errorResult("Invalid Kodi add-on id: $addonId")
            }
            ensureShim(app)
            val baseAddons = addonsDir(app).canonicalFile
            val addonDir = File(baseAddons, addonId).canonicalFile
            if (!addonDir.path.startsWith(baseAddons.path + File.separator)) {
                return errorResult("Invalid Kodi add-on path for $addonId")
            }
            if (!File(addonDir, "addon.xml").isFile) {
                return errorResult("Add-on files not found for $addonId. Try reinstalling the ZIP.")
            }
            val entryPoint = findEntryPoint(addonDir)
                ?: return errorResult("No Python entry script found in $addonId/addon.xml.")

            val home = File(runtimeRoot(app), "home/$addonId").apply { mkdirs() }
            runCatching {
                migrateHome(app.filesDir, home, addonId, addonsDir(app).list().orEmpty().toList())
            }

            // Decided per device, never per add-on or run: add-on code can't choose to run outside the sandbox.
            if (KodiSandbox.available(app)) {
                return runIsolated(app, addonDir, entryPoint, pluginUrl, searchQuery, selectIndex)
            }

            // Ensure bundled Python 3 runtime from youtubedl-android is unpacked & ready
            val pyBase = File(app.noBackupFilesDir, "youtubedl-android/packages/python")
            val pythonBin = File(app.applicationInfo.nativeLibraryDir, "libpython.so")
            val initErr = ensurePythonRuntime(app, pythonBin, pyBase)
            if (initErr != null) {
                return errorResult(initErr)
            }

            // The add-on's own home (above) and scratch space, so "~" and temporary files don't land among the app's files.
            val tmpDir = File(app.cacheDir, "kodi-tmp/$addonId").apply { mkdirs() }
            val outFile = File.createTempFile("cosmi-kodi-", ".json", tmpDir)
            try {
                val pyPaths = buildPythonPath(app, addonDir)
                val runner = File(shimDir(app), "_cosmi_runner.py")
                // -s: no user site-packages, where an add-on could leave code that every later run would load.
                val pb = ProcessBuilder(pythonBin.absolutePath, "-s", "-u", runner.absolutePath)
                pb.directory(addonDir)
                val env = pb.environment()
                val system = SYSTEM_ENV.mapNotNull { k -> env[k]?.let { k to it } }
                env.clear()
                env.putAll(system)
                val mark = java.util.UUID.randomUUID().toString()
                env[RUN_MARK] = mark
                val ffmpegLib = File(app.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib").absolutePath
                env["LD_LIBRARY_PATH"] = "${pyBase.absolutePath}/usr/lib:$ffmpegLib"
                env["PYTHONHOME"] = "${pyBase.absolutePath}/usr"
                env["SSL_CERT_FILE"] = "${pyBase.absolutePath}/usr/etc/tls/cert.pem"
                env["TMPDIR"] = tmpDir.absolutePath
                env["HOME"] = home.absolutePath
                env["PYTHONDONTWRITEBYTECODE"] = "1"
                env["PYTHONIOENCODING"] = "utf-8"
                env["PYTHONPATH"] = pyPaths.joinToString(File.pathSeparator)
                env["COSMI_ADDON_ID"] = addonId
                env["COSMI_ADDON_DIR"] = addonDir.absolutePath
                env["COSMI_ENTRY_SCRIPT"] = File(addonDir, entryPoint).absolutePath
                env["COSMI_RUNTIME_DIR"] = runtimeRoot(app).absolutePath
                env["COSMI_PLUGIN_URL"] = if (pluginUrl.isNullOrBlank()) "plugin://$addonId/" else pluginUrl
                env["COSMI_RESULTS_FILE"] = outFile.absolutePath
                searchQuery?.let { env["COSMI_SEARCH_QUERY"] = it }
                selectIndex?.let { env["COSMI_SELECT_INDEX"] = it.toString() }

                pb.redirectErrorStream(true)
                val proc = pb.start()
                val run = Run(proc, mark)
                var handedOver = false
                try {
                    val logBuf = ByteArrayOutputStream()
                    val reader = Thread({
                        runCatching {
                            proc.inputStream.use { input ->
                                val buf = ByteArray(4096)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    if (logBuf.size() < 64 * 1024) logBuf.write(buf, 0, n)
                                }
                            }
                        }
                    }, "kodi-plugin-log").apply { isDaemon = true; start() }

                    var proxyJson: String? = null
                    val deadline = System.currentTimeMillis() + RUN_TIMEOUT_SEC * 1000L
                    while (System.currentTimeMillis() < deadline) {
                        if (!proc.isAlive) break
                        if (outFile.isFile && outFile.length() > 2) {
                            val candidate = readResults(outFile)
                            if (candidate.trim().endsWith("}")) {
                                val probe = parseRunResult(candidate, "")
                                if (probe.resolved != null && isLocalProxyUrl(probe.resolved.url)) {
                                    proxyJson = candidate
                                    break
                                }
                            }
                        }
                        try { Thread.sleep(100) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); break }
                    }
                    if (proxyJson != null) {
                        replaceActiveProxy(run)
                        handedOver = true
                        return parseRunResult(proxyJson, logBuf.toString(Charsets.UTF_8.name()).trim())
                    }
                    if (proc.isAlive) {
                        return errorResult("Kodi add-on timed out after ${RUN_TIMEOUT_SEC}s.", logBuf.toString(Charsets.UTF_8.name()))
                    }
                    runCatching { reader.join(500) }
                    val log = logBuf.toString(Charsets.UTF_8.name()).trim()
                    if (!outFile.isFile || outFile.length() == 0L) {
                        val msg = if (log.isEmpty()) "Add-on exited without returning any items (exit ${proc.exitValue()})."
                        else summarizePythonError(log)
                        return errorResult(msg, log)
                    }
                    return parseRunResult(readResults(outFile), log)
                } finally {
                    // Every way out, errors included.
                    if (!handedOver) kill(run)
                }
            } finally {
                runCatching { outFile.delete() }
            }
        } catch (ex: Exception) {
            val rawMsg = ex.message ?: ex.javaClass.simpleName
            errorResult(summarizePythonError(rawMsg), rawMsg)
        }
    }

    private var sandboxProxy: KodiSandbox.Session? = null

    /** [runPlugin] in the isolated process: the add-on sees copies of its own files and modules, under /kodi. */
    private fun runIsolated(
        app: Context,
        addonDir: File,
        entryPoint: String,
        pluginUrl: String?,
        searchQuery: String?,
        selectIndex: Int?
    ): RunResult {
        val addonId = addonDir.name
        val root = runtimeRoot(app).canonicalFile
        val modules = pathModules(app, addonDir).map { File(it).canonicalFile.relativeTo(root).invariantSeparatorsPath }
        val moduleIds = modules.map { it.split('/')[1] }
        // Settings of the modules the add-on declares are shared with it, as in Kodi.
        val declared = modulePaths(addonsDir(app), addonDir).map { File(it).canonicalFile.relativeTo(root).invariantSeparatorsPath.split('/')[1] }
        val writable = listOf("home/$addonId") + (listOf(addonId) + declared).distinct().map { "userdata/addon_data/$it" }
        writable.forEach { File(root, it).mkdirs() }
        val dirs = listOf("shim", "addons/$addonId") + moduleIds.distinct().map { "addons/$it" } + writable

        val env = JSONObject()
            .put("COSMI_ADDON_ID", addonId)
            .put("COSMI_ADDON_DIR", "/kodi/addons/$addonId")
            .put("COSMI_ENTRY_SCRIPT", "/kodi/addons/$addonId/$entryPoint")
            .put("COSMI_RUNTIME_DIR", "/kodi")
            .put("COSMI_PLUGIN_URL", if (pluginUrl.isNullOrBlank()) "plugin://$addonId/" else pluginUrl)
            .put("COSMI_RESULTS_FILE", "/kodi/temp/results.json")
            .put("HOME", "/kodi/home/$addonId")
            .put("TMPDIR", "/kodi/temp")
        searchQuery?.let { env.put("COSMI_SEARCH_QUERY", it) }
        selectIndex?.let { env.put("COSMI_SELECT_INDEX", it.toString()) }
        val meta = JSONObject()
            .put("env", env)
            .put("path", JSONArray(listOf("/kodi/shim", "/kodi/addons/$addonId") + modules.map { "/kodi/$it" }))
            .put("cwd", "/kodi/addons/$addonId")
            .put("runner", "/kodi/shim/_cosmi_runner.py")

        // Paths the add-on reports (its icons, local files of its own) are copies of these.
        fun parsed(json: String, log: String) =
            parseRunResult(json.replace(Regex("\"/kodi/(?![^\"]*\\.\\.)"), Regex.escapeReplacement("\"${root.path}/")), log)
        fun proxy(s: KodiSandbox.Session) =
            s.results?.let { parsed(it, "") }?.resolved?.let { isLocalProxyUrl(it.url) } == true

        var session: KodiSandbox.Session? = KodiSandbox.open(app, meta, root, dirs, writable)
        try {
            val s = session!!
            s.await(RUN_TIMEOUT_SEC * 1000L) { proxy(it) }
            val json = s.results
            if (json != null && proxy(s)) {
                val result = parsed(json, s.log)
                replaceSandboxProxy(s)
                session = null // stays up to serve the stream
                return result
            }
            if (!s.done) return errorResult("Kodi add-on timed out after ${RUN_TIMEOUT_SEC}s.", s.log)
            if (json == null) {
                val why = s.log.ifEmpty { s.error.orEmpty() }
                val msg = if (why.isEmpty()) "Add-on exited without returning any items." else summarizePythonError(why)
                return errorResult(msg, why)
            }
            return parsed(json, s.log)
        } finally {
            session?.close()
        }
    }

    @Synchronized
    private fun replaceSandboxProxy(session: KodiSandbox.Session?) {
        val old = sandboxProxy
        sandboxProxy = session
        // Closing waits for the process to end, and this is also called from the main thread.
        if (old != null) Thread { old.close() }.start()
    }

    /** The results file is written by add-on code: never read more than [MAX_RESULTS_BYTES] of it. */
    internal fun readResults(file: File): String =
        file.inputStream().use { it.readCapped(MAX_RESULTS_BYTES).toString(Charsets.UTF_8) }

    /** Parses a Kodi stream URL (including pipe-separated `url|User-Agent=...&Referer=...`) into [StreamTarget]. */
    fun toStreamTarget(item: PluginItem, label: String = item.label): StreamTarget {
        var raw = item.url.trim()
        if (raw.startsWith("//")) raw = "https:$raw"
        var streamUrl = raw
        var userAgent: String? = null
        var referrer: String? = null
        val extraHeaders = ArrayList<String>()
        val headerBlob = StringBuilder()
        val pipe = raw.indexOf('|')
        if (pipe > 0) {
            streamUrl = raw.substring(0, pipe).trim()
            headerBlob.append(raw.substring(pipe + 1))
        }
        if (item.streamHeaders.isNotBlank()) {
            if (headerBlob.isNotEmpty()) headerBlob.append('&')
            headerBlob.append(item.streamHeaders.trim())
        }
        if (headerBlob.isNotEmpty()) {
            for (pair in headerBlob.toString().split("&")) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val k = urlDecode(pair.substring(0, eq)).replace("\r", "").replace("\n", "").trim()
                val v = urlDecode(pair.substring(eq + 1)).replace("\r", "").replace("\n", "").trim()
                if (k.isEmpty() || v.isEmpty()) continue
                when (k.lowercase(Locale.ROOT)) {
                    "user-agent" -> userAgent = v
                    "referer", "referrer" -> referrer = v
                    "verifypeer", "seekable", "connection-timeout" -> Unit
                    else -> extraHeaders += "$k: $v"
                }
            }
        }
        if ((streamUrl.startsWith("http://") || streamUrl.startsWith("https://")) && userAgent == null) {
            userAgent = BROWSER_UA
        }
        val subs = item.subtitles.mapIndexedNotNull { i, s ->
            val su = s.trim().let { if (it.startsWith("//")) "https:$it" else it }
            if (su.isBlank()) null else MpvPlayer.ExternalSub(su, "Subtitle ${i + 1}", null, key = 9300 + i)
        }
        return StreamTarget(
            url = streamUrl,
            label = label.ifBlank { item.label },
            extras = StreamExtras(userAgent = userAgent, referrer = referrer, subtitles = subs, headers = extraHeaders)
        )
    }

    /** Automatically searches an installed Kodi video plugin for a movie or episode. */
    fun searchStreamsForTitle(
        ctx: Context,
        addon: KodiZipAddon,
        title: String,
        year: String,
        isSeries: Boolean,
        season: Int?,
        episode: Int?
    ): List<DiscoveredStream> {
        if (!addon.isVideoPlugin || title.isBlank()) return emptyList()
        lastSearchNoticeMap.remove(addon.id)
        try {
            ensureExtracted(ctx, addon)
        } catch (_: IOException) {
            return emptyList()
        }
        val addonId = addon.id
        val rootItems = runCachedMenu(ctx, addonId, "plugin://$addonId/")
        if (rootItems.isEmpty()) return emptyList()

        val searchCandidates = ArrayList<PluginItem>()
        val seen = HashSet<String>()
        for (pi in rootItems) {
            if (isSearchLabel(pi.label, isSeries) && seen.add(pi.url)) searchCandidates += pi
        }
        val catFolders = rootItems.filter { matchesCategoryLabel(it.label, isSeries) }.toMutableList()
        for (pi in rootItems) {
            val nl = norm(pi.label)
            if ((nl.contains("kategori") || nl.contains("categor")) && pi !in catFolders) catFolders += pi
        }
        for (i in 0 until minOf(3, catFolders.size)) {
            val subItems = runCachedMenu(ctx, addonId, normalizePluginUrl(catFolders[i].url, addonId))
            for (si in subItems) {
                if (isSearchLabel(si.label, isSeries) && seen.add(si.url)) searchCandidates += si
            }
        }
        if (searchCandidates.isEmpty()) return emptyList()

        val queries = buildSearchQueries(title)
        val searchResults = ArrayList<PluginItem>()
        for (i in 0 until minOf(3, searchCandidates.size)) {
            val sUrl = normalizePluginUrl(searchCandidates[i].url, addonId)
            for (q in queries) {
                val sr = runSearchFollowingNested(ctx, addonId, sUrl, q, isSeries, 0)
                if (sr.resolved != null && sr.resolved.url.isNotBlank()) {
                    return listOf(DiscoveredStream(addonId, addon.name, sr.resolved.label, addon.name, sr.resolved))
                }
                if (sr.items.isNotEmpty()) {
                    for (pi in sr.items) {
                        if (isVipLockNotice(pi.label) || isVipLockNotice(pi.plot)) {
                            lastSearchNoticeMap[addonId] = "${addon.name}'s built-in search requires VIP — tap Browse to pick from free categories."
                        }
                    }
                    val matched = rankTitleMatches(sr.items, title, year)
                    if (matched.isNotEmpty()) {
                        searchResults += matched
                        break
                    }
                }
            }
            if (searchResults.isNotEmpty()) break
        }
        if (searchResults.isEmpty()) return emptyList()

        val found = ArrayList<DiscoveredStream>()
        for (t in 0 until minOf(2, searchResults.size)) {
            val match = searchResults[t]
            if (!isSeries) {
                collectStreamsFromLeaf(ctx, addon, match, match.label, found)
            } else {
                collectSeriesEpisodeStreams(ctx, addon, match, season, episode, found)
            }
            if (found.isNotEmpty()) break
        }
        return found
    }

    /** Resolves a Kodi stream item through any `setResolvedUrl`, redirect, or `Dialog.select` pickers. */
    fun resolveToPlayable(
        ctx: Context,
        addonId: String,
        addonName: String,
        item: PluginItem,
        pickOption: ((String, List<String>) -> Int?)? = null
    ): StreamTarget? {
        if (item.url.isBlank()) throw IOException("Empty Kodi stream URL")
        if (item.isDirectStream && !item.folder) return toStreamTarget(item, item.label)
        var url = normalizePluginUrl(item.url, addonId)
        var selIdx: Int? = null
        for (step in 0 until 5) {
            val r = runPlugin(ctx, addonId, url, null, selIdx)
            selIdx = null
            if (r.resolved != null && r.resolved.url.isNotBlank()) {
                if (r.resolved.isDirectStream) return toStreamTarget(r.resolved, r.resolved.label.ifBlank { item.label })
                url = normalizePluginUrl(r.resolved.url, addonId)
                continue
            }
            if (r.selectOptions.isNotEmpty()) {
                val chosen = pickOption?.invoke(r.selectHeading.ifBlank { "Choose quality / server" }, r.selectOptions) ?: 0
                if (chosen < 0) return null
                selIdx = chosen
                continue
            }
            if (r.redirectUrl.isNotBlank() && r.redirectUrl != url) {
                val red = normalizePluginUrl(r.redirectUrl, addonId)
                if (red.startsWith("http://") || red.startsWith("https://")) {
                    return toStreamTarget(PluginItem(label = item.label, url = red, playable = true), item.label)
                }
                url = red
                continue
            }
            if (r.items.isNotEmpty()) {
                val picked = if (r.items.size == 1 || pickOption == null) {
                    r.items.first()
                } else {
                    val labels = r.items.map { it.label + if (it.label2.isBlank()) "" else " · ${it.label2}" }
                    val chosen = pickOption("Choose source ($addonName)", labels) ?: return null
                    if (chosen !in r.items.indices) return null
                    r.items[chosen]
                }
                if (picked.isDirectStream && !picked.folder) return toStreamTarget(picked, picked.label)
                url = normalizePluginUrl(picked.url, addonId)
                continue
            }
            if (r.error.isNotBlank()) throw IOException(r.error)
            break
        }
        throw IOException("$addonName did not return a playable stream URL for this item.")
    }

    // ---------- Internals ----------

    private fun runCachedMenu(ctx: Context, addonId: String, url: String): List<PluginItem> {
        val key = "$addonId|$url"
        val now = System.currentTimeMillis()
        menuCache[key]?.takeIf { now - it.atMs < MENU_CACHE_TTL_MS }?.let { return it.items }
        val r = runPlugin(ctx, addonId, url)
        if (r.items.isNotEmpty()) {
            menuCache[key] = CachedMenu(now, r.items)
            return r.items
        }
        // An OS block is not "no results": keep it so the search can say which setting the add-on needs.
        if (r.error.startsWith("Blocked by OS Exploit Protection")) lastSearchNoticeMap[addonId] = r.error
        return emptyList()
    }

    private fun runSearchFollowingNested(
        ctx: Context,
        addonId: String,
        url: String,
        query: String,
        isSeries: Boolean,
        depth: Int
    ): RunResult {
        var r = runPlugin(ctx, addonId, url, searchQuery = query)
        if (r.selectOptions.isNotEmpty()) {
            var best = 0
            for (i in r.selectOptions.indices) {
                val opt = norm(r.selectOptions[i])
                if (isSeries && (opt.contains("dizi") || opt.contains("series") || opt.contains("tv"))) { best = i; break }
                if (!isSeries && (opt.contains("film") || opt.contains("movie"))) { best = i; break }
            }
            r = runPlugin(ctx, addonId, url, searchQuery = query, selectIndex = best)
        }
        if (r.items.isEmpty() && r.redirectUrl.isNotBlank() && r.redirectUrl != url) {
            r = runPlugin(ctx, addonId, normalizePluginUrl(r.redirectUrl, addonId), searchQuery = query)
        }
        if (r.resolved != null || depth >= 2 || r.items.isEmpty()) return r
        if (r.items.size <= 8) {
            val nested = r.items.firstOrNull { pi ->
                val nl = norm(pi.label)
                nl.contains("yeni ara") || nl.contains("new search") || nl == "ara" || nl == "arama"
                    || (isSeries && nl.contains("dizi") && nl.contains("ara"))
                    || (!isSeries && nl.contains("film") && nl.contains("ara"))
            }
            if (nested != null && nested.url != url) {
                val deeper = runSearchFollowingNested(ctx, addonId, normalizePluginUrl(nested.url, addonId), query, isSeries, depth + 1)
                if (deeper.items.isNotEmpty() || deeper.resolved != null) return deeper
            }
        }
        return r
    }

    private fun collectSeriesEpisodeStreams(
        ctx: Context,
        addon: KodiZipAddon,
        showItem: PluginItem,
        season: Int?,
        episode: Int?,
        out: MutableList<DiscoveredStream>
    ) {
        val showRes = runPlugin(ctx, addon.id, normalizePluginUrl(showItem.url, addon.id))
        if (showRes.items.isEmpty()) {
            if (showRes.resolved != null && showRes.resolved.url.isNotBlank()) {
                out += DiscoveredStream(addon.id, addon.name, showItem.label, addon.name, showRes.resolved)
            }
            return
        }
        val sNum = season ?: 1
        val eNum = episode ?: 1
        val directEp = findMatchingEpisode(showRes.items, sNum, eNum)
        if (directEp != null) {
            collectStreamsFromLeaf(ctx, addon, directEp, "${showItem.label} · ${directEp.label}", out)
            if (out.isNotEmpty()) return
        }
        val seasonFolder = findMatchingSeason(showRes.items, sNum) ?: return
        val seasonRes = runPlugin(ctx, addon.id, normalizePluginUrl(seasonFolder.url, addon.id))
        val ep = findMatchingEpisode(seasonRes.items, sNum, eNum) ?: return
        collectStreamsFromLeaf(ctx, addon, ep, "${showItem.label} · ${ep.label}", out)
    }

    private fun collectStreamsFromLeaf(
        ctx: Context,
        addon: KodiZipAddon,
        leaf: PluginItem,
        contextTitle: String,
        out: MutableList<DiscoveredStream>
    ) {
        if ((leaf.isDirectStream && !leaf.folder) || (!leaf.folder && leaf.playable)) {
            out += DiscoveredStream(addon.id, addon.name, leaf.label, contextTitle, leaf)
            return
        }
        val res = runPlugin(ctx, addon.id, normalizePluginUrl(leaf.url, addon.id))
        if (res.resolved != null && res.resolved.url.isNotBlank()) {
            out += DiscoveredStream(addon.id, addon.name, leaf.label, contextTitle, res.resolved)
            return
        }
        if (res.selectOptions.isNotEmpty()) {
            out += DiscoveredStream(addon.id, addon.name, leaf.label, "$contextTitle · ${res.selectOptions.size} sources", leaf)
            return
        }
        var added = 0
        for (pi in res.items) {
            if (isMetaNoise(pi.label)) continue
            val det = pi.plot.ifBlank { pi.label2.ifBlank { contextTitle } }
            out += DiscoveredStream(addon.id, addon.name, pi.label, det, pi)
            if (++added >= 16) break
        }
        if (added == 0 && leaf.url.isNotBlank()) {
            out += DiscoveredStream(addon.id, addon.name, leaf.label, contextTitle, leaf)
        }
    }

    private fun downloadAndImportZip(ctx: Context, zipUrl: String, fallbackId: String): KodiZipAddon {
        val bytes = fetchBytes(zipUrl, 48 * 1024 * 1024, "application/zip, application/octet-stream, */*")
        val imported = KodiZipAddons.importZip(ctx) { ByteArrayInputStream(bytes) }
        // Remember where it came from so backups can re-download add-ons too big to embed.
        KodiZipAddons.update(ctx) { list ->
            list.map { if (it.id.equals(imported.id, ignoreCase = true)) it.copy(sourceUrl = zipUrl) else it }
        }
        return imported.copy(sourceUrl = zipUrl)
    }

    private fun extractZipToRuntime(ctx: Context, zipFile: File, addonId: String): File = synchronized(extractLock) {
        extractAddonZip(zipFile, addonsDir(ctx), addonId)
    }

    /**
     * Unpacks an add-on next to its directory and then swaps it in: an update leaves none of the old files, and a
     * failed one leaves the old version as it was.
     */
    internal fun extractAddonZip(zipFile: File, addons: File, addonId: String): File {
        if (!KodiZipAddons.isValidAddonId(addonId)) throw IOException("Invalid addon id: $addonId")
        addons.mkdirs()
        val base = addons.canonicalFile
        val target = File(base, addonId)
        // Leading dots: never a valid add-on id.
        val fresh = File(base, ".new-$addonId")
        val old = File(base, ".old-$addonId")
        deleteTree(fresh)
        deleteTree(old)
        try {
            unpack(zipFile, fresh)
            if (!File(fresh, "addon.xml").isFile) throw IOException("This ZIP does not contain a Kodi addon.xml file")
            val had = Files.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS)
            if (had) Files.move(target.toPath(), old.toPath(), StandardCopyOption.ATOMIC_MOVE)
            try {
                Files.move(fresh.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (e: IOException) {
                if (had) Files.move(old.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                throw e
            }
        } finally {
            runCatching { deleteTree(fresh) }
            runCatching { deleteTree(old) }
        }
        return target
    }

    private fun unpack(zipFile: File, targetRoot: File) {
        val prefix = findAddonPrefixInZip(zipFile)
        targetRoot.mkdirs()
        var totalOut = 0L
        var entries = 0
        val buf = ByteArray(16 * 1024)
        zipFile.inputStream().use { fis ->
            ZipInputStream(fis).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    if (++entries > 8000) throw IOException("Uncompressed ZIP exceeds limit")
                    val name = e.name.replace('\\', '/')
                    if (name.isBlank() || name.startsWith("/") || ".." in name) continue
                    val rel = if (prefix.isNotEmpty()) {
                        if (!name.startsWith(prefix)) continue
                        name.substring(prefix.length)
                    } else name
                    if (rel.isBlank()) continue
                    val dest = File(targetRoot, rel).canonicalFile
                    if (!dest.path.startsWith(targetRoot.path + File.separator)) continue
                    if (e.isDirectory) {
                        dest.mkdirs()
                    } else {
                        dest.parentFile?.mkdirs()
                        dest.outputStream().use { out ->
                            while (true) {
                                val n = zis.read(buf)
                                if (n < 0) break
                                totalOut += n
                                if (totalOut > MAX_ZIP_BYTES * 4) throw IOException("Uncompressed ZIP exceeds limit")
                                out.write(buf, 0, n)
                            }
                        }
                    }
                }
            }
        }
    }

    /** Deletes without following symlinks (File.deleteRecursively does, and add-on code can plant one to our files). */
    internal fun deleteTree(file: File) {
        val root = file.toPath()
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(root, object : SimpleFileVisitor<Path>() {
            override fun visitFile(f: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.delete(f)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        })
    }

    /** A new ZIP for an add-on that is already unpacked replaces the unpacked code too (else the old one keeps running). */
    fun updateExtracted(ctx: Context, zipFile: File, addonId: String) = synchronized(extractLock) {
        if (File(addonsDir(ctx), addonId).isDirectory) {
            extractZipToRuntime(ctx, zipFile, addonId)
            forget(addonId)
        }
    }

    /** Removes an add-on's unpacked code (its userdata stays). */
    fun removeExtracted(ctx: Context, addonId: String) = synchronized(extractLock) {
        if (KodiZipAddons.isValidAddonId(addonId)) {
            runCatching { deleteTree(File(addonsDir(ctx), addonId)) }
            origins(ctx).edit().remove(addonId).apply()
            forget(addonId)
        }
    }

    private fun forget(addonId: String) {
        depsResolved.clear() // another add-on may import this one
        repoDepsCache = null
        menuCache.keys.removeAll { it.startsWith("$addonId|") }
    }

    private fun findAddonPrefixInZip(zipFile: File): String {
        var best = ""
        var bestDepth = Int.MAX_VALUE
        zipFile.inputStream().use { fis ->
            ZipInputStream(fis).use { zis ->
                var seen = 0
                while (seen++ < 2000) {
                    val e = zis.nextEntry ?: break
                    if (e.isDirectory) continue
                    val name = e.name.replace('\\', '/')
                    val lower = name.lowercase(Locale.ROOT)
                    if (lower == "addon.xml" || lower.endsWith("/addon.xml")) {
                        val depth = name.split('/').size
                        if (depth < bestDepth) {
                            bestDepth = depth
                            val slash = name.lastIndexOf('/')
                            best = if (slash >= 0) name.substring(0, slash + 1) else ""
                        }
                    }
                }
            }
        }
        return best
    }

    /** False when a module was missing and the official catalog couldn't be fetched (worth another try later). */
    private fun resolveDependencies(
        ctx: Context,
        addonDir: File,
        repoCatalog: List<RepoAddon>,
        visited: MutableSet<String>,
        onStatus: ((String) -> Unit)?
    ): Boolean {
        val xmlFile = File(addonDir, "addon.xml")
        if (!xmlFile.isFile) return true
        val xml = runCatching { xmlFile.readText(Charsets.UTF_8) }.getOrNull() ?: return true
        val deps = parseRequires(xml)
        var complete = true

        for (depId in deps) {
            val key = depId.lowercase(Locale.ROOT)
            if (key.startsWith("xbmc.") || key.startsWith("kodi.") || !KodiZipAddons.isValidAddonId(depId) || !visited.add(key)) continue
            val existing = File(addonsDir(ctx), depId)
            if (File(existing, "addon.xml").isFile) {
                if (!resolveDependencies(ctx, existing, repoCatalog, visited, onStatus)) complete = false
                continue
            }
            val official = loadOfficialKodiDeps()
            if (official == null) complete = false
            val found = pickDependency(depId, official, repoCatalog) { loadRepoDeps(ctx) }
            if (found != null && found.zipUrl.isNotBlank()) {
                runCatching {
                    onStatus?.invoke("Installing dependency $depId…")
                    val bytes = fetchBytes(found.zipUrl, 24 * 1024 * 1024, "application/zip, */*")
                    val tmp = File.createTempFile("cosmi-kodi-dep-", ".zip", ctx.cacheDir)
                    try {
                        tmp.writeBytes(bytes)
                        val depDir = extractZipToRuntime(ctx, tmp, depId)
                        origins(ctx).edit().putString(depId, originOf(found.zipUrl)).apply()
                        if (!resolveDependencies(ctx, depDir, repoCatalog, visited, onStatus)) complete = false
                    } finally {
                        tmp.delete()
                    }
                }
            }
        }
        return complete
    }

    /**
     * Where a missing module comes from. Modules are shared by every add-on, so the official catalog always wins and a
     * third-party repository only supplies what that catalog lacks; unknown ([official] null) means nothing.
     */
    internal fun pickDependency(
        id: String,
        official: List<RepoAddon>?,
        repoCatalog: List<RepoAddon>,
        others: () -> List<RepoAddon>
    ): RepoAddon? {
        if (official == null) return null
        fun List<RepoAddon>.named() = firstOrNull { it.id.equals(id, ignoreCase = true) }
        return official.named() ?: repoCatalog.named() ?: others().named()
    }

    /** Fetched, not read from the marketplace's cache file: add-on code could have rewritten that. */
    private fun loadOfficialKodiDeps(): List<RepoAddon>? {
        officialDepsCache?.let { (at, list) ->
            if (System.currentTimeMillis() - at < (if (list == null) DEPS_RETRY_MS else DEPS_TTL_MS)) return list
        }
        val list = runCatching { parseAddonsXml(fetchXmlMaybeGzip(AddonMarketplace.KODI_REPO_URL), AddonMarketplace.KODI_MIRROR_BASE) }
            .getOrNull()?.takeIf { it.isNotEmpty() }
        officialDepsCache = System.currentTimeMillis() to list
        return list
    }

    private fun loadRepoDeps(ctx: Context): List<RepoAddon> {
        repoDepsCache?.let { (at, list) -> if (System.currentTimeMillis() - at < DEPS_TTL_MS) return list }
        val out = ArrayList<RepoAddon>()
        for (kz in KodiZipAddons.loadInstalled(ctx)) {
            if (kz.enabled && kz.isRepository) {
                runCatching { out += fetchRepoAddons(kz) }
            }
        }
        repoDepsCache = System.currentTimeMillis() to out
        return out
    }

    private fun buildPythonPath(ctx: Context, addonDir: File): List<String> =
        listOf(shimDir(ctx).absolutePath, addonDir.absolutePath) + pathModules(ctx, addonDir)

    private fun pathModules(ctx: Context, addonDir: File): List<String> {
        val origins = moduleOrigins(ctx)
        return modulePaths(addonsDir(ctx), addonDir, origins, origins[addonDir.name].orEmpty())
    }

    private fun origins(ctx: Context) = ctx.applicationContext.getSharedPreferences("cosmistream_kodi_origins", Context.MODE_PRIVATE)

    /** Where each unpacked add-on came from: [OFFICIAL], a third-party repository's folder, or "" (unknown). */
    private fun moduleOrigins(ctx: Context): Map<String, String> {
        val out = HashMap<String, String>()
        origins(ctx).all.forEach { (id, origin) -> if (origin is String) out[id] = origin }
        // Installed as an add-on of its own: its ZIP's address says where its code is from.
        KodiZipAddons.loadInstalled(ctx).forEach { out[it.id] = originOf(it.sourceUrl) }
        return out
    }

    internal const val OFFICIAL = "official"

    internal fun originOf(zipUrl: String): String = when {
        zipUrl.isBlank() -> ""
        zipUrl.startsWith(AddonMarketplace.KODI_MIRROR_BASE) && ".." !in zipUrl -> OFFICIAL
        else -> zipUrl.substringBeforeLast('/').substringBeforeLast('/') // <datadir>/<id>/<id>-<version>.zip
    }

    /**
     * Modules installed before origins were recorded: where the official catalog has that very version, its copy
     * replaces the unpacked one and counts as official. Once per process; others stay for add-ons that declare them.
     */
    private fun adoptModules(ctx: Context) {
        if (adopted) return
        val known = moduleOrigins(ctx)
        val unknown = addonsDir(ctx).listFiles().orEmpty()
            .filter { it.name.startsWith("script.module.") && it.name !in known }
            .associate { it.name to versionOf(it) }
        if (unknown.isNotEmpty()) {
            val official = loadOfficialKodiDeps() ?: return
            for (dep in sameVersions(unknown, official)) {
                runCatching {
                    val tmp = File.createTempFile("cosmi-kodi-dep-", ".zip", ctx.cacheDir)
                    try {
                        tmp.writeBytes(fetchBytes(dep.zipUrl, 24 * 1024 * 1024, "application/zip, */*"))
                        extractZipToRuntime(ctx, tmp, dep.id)
                        origins(ctx).edit().putString(dep.id, OFFICIAL).apply()
                    } finally {
                        tmp.delete()
                    }
                }
            }
        }
        adopted = true
    }

    @Volatile private var adopted = false

    private fun versionOf(addonDir: File): String =
        runCatching { KodiZipAddons.parseAddonXml(File(addonDir, "addon.xml").readText()).version }.getOrDefault("")

    internal fun sameVersions(installed: Map<String, String>, official: List<RepoAddon>): List<RepoAddon> =
        official.filter { it.zipUrl.isNotBlank() && it.version.isNotBlank() && installed[it.id] == it.version }

    /**
     * Library folders of the modules [addonDir] may import: first those it declares, directly or through them. After
     * them, so that add-ons relying on a module they don't declare keep working, the installed ones from the official
     * catalog and from the add-on's own repository; another third party's code is only there for who declares it.
     */
    internal fun modulePaths(
        addons: File,
        addonDir: File,
        origins: Map<String, String> = emptyMap(),
        ownOrigin: String = ""
    ): List<String> {
        val paths = LinkedHashSet<String>()
        val seen = HashSet<String>()
        val todo = ArrayDeque<File>().apply { add(addonDir) }
        val others = origins.filter { (_, o) -> o == OFFICIAL || (o.isNotEmpty() && o == ownOrigin) }.keys.sorted()
        var declared = true
        while (todo.isNotEmpty() || declared) {
            if (todo.isEmpty()) { // everything declared is in: now the rest
                declared = false
                others.filter { KodiZipAddons.isValidAddonId(it) && seen.add(it) }.forEach { todo.add(File(addons, it)) }
                continue
            }
            val dir = todo.removeFirst()
            val xml = runCatching { File(dir, "addon.xml").readText(Charsets.UTF_8) }.getOrNull() ?: continue
            for (dep in parseRequires(xml)) {
                if (declared && KodiZipAddons.isValidAddonId(dep) && seen.add(dep)) todo.add(File(addons, dep))
            }
            if (dir == addonDir) continue
            for (em in EXT_TAG_RE.findAll(xml)) {
                val attrs = parseAttrs(em.groupValues[1])
                if (!attrs["point"].equals("xbmc.python.module", ignoreCase = true)) continue
                runCatching {
                    val lib = clean(attrs["library"])
                    val dirCanon = dir.canonicalFile
                    val libPath = (if (lib.isEmpty()) File(dirCanon, "lib") else File(dirCanon, lib)).canonicalFile
                    if ((libPath == dirCanon || libPath.path.startsWith(dirCanon.path + File.separator)) && libPath.isDirectory) {
                        paths += libPath.absolutePath
                    }
                }
            }
        }
        return paths.toList()
    }

    private fun findEntryPoint(addonDir: File): String? {
        val dirCanon = addonDir.canonicalFile
        val xml = File(dirCanon, "addon.xml").readText(Charsets.UTF_8)
        for (em in EXT_TAG_RE.findAll(xml)) {
            val attrs = parseAttrs(em.groupValues[1])
            val pt = clean(attrs["point"]).lowercase(Locale.ROOT)
            if (pt == "xbmc.python.pluginsource" || pt == "xbmc.python.script") {
                val lib = clean(attrs["library"])
                if (lib.isNotEmpty()) {
                    val candidate = File(dirCanon, lib).canonicalFile
                    if (candidate.path.startsWith(dirCanon.path + File.separator) && candidate.isFile) return lib
                }
            }
        }
        for (fallback in listOf("default.py", "addon.py", "main.py")) {
            if (File(dirCanon, fallback).isFile) return fallback
        }
        return null
    }

    private fun parseRunResult(jsonText: String, log: String): RunResult {
        return try {
            val root = JSONObject(jsonText)
            val items = ArrayList<PluginItem>()
            root.optJSONArray("items")?.let { arr ->
                for (i in 0 until arr.length()) parseItem(arr.optJSONObject(i))?.let { items += it }
            }
            val resolved = parseItem(root.optJSONObject("resolved"))
            val selectOptions = ArrayList<String>()
            root.optJSONArray("selectOptions")?.let { arr ->
                for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotEmpty() }?.let { selectOptions += stripKodiTags(it) }
            }
            val notices = ArrayList<String>()
            root.optJSONArray("notices")?.let { arr ->
                for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { notices += stripKodiTags(it) }
            }
            RunResult(
                items = items,
                resolved = resolved,
                redirectUrl = clean(root.optString("redirect")),
                inputHeading = clean(root.optString("inputHeading")),
                inputDefault = clean(root.optString("inputDefault")),
                selectHeading = clean(root.optString("selectHeading")),
                selectOptions = selectOptions,
                notices = notices,
                error = clean(root.optString("error")),
                stderrLog = log
            )
        } catch (ex: Exception) {
            errorResult("Couldn't read Kodi plugin output: ${ex.message}", log)
        }
    }

    private fun parseItem(o: JSONObject?): PluginItem? {
        if (o == null) return null
        val url = clean(o.optString("url"))
        val label = stripKodiTags(clean(o.optString("label"))).ifEmpty { url }
        if (url.isEmpty() && label.isEmpty()) return null
        val subs = ArrayList<String>()
        o.optJSONArray("subtitles")?.let { sa ->
            for (i in 0 until sa.length()) sa.optString(i).takeIf { it.isNotBlank() }?.let { subs += it }
        }
        return PluginItem(
            label = label,
            label2 = stripKodiTags(clean(o.optString("label2"))),
            url = url,
            folder = o.optBoolean("folder", false),
            playable = o.optBoolean("playable", false),
            thumb = clean(o.optString("thumb")),
            fanart = clean(o.optString("fanart")),
            plot = stripKodiTags(clean(o.optString("plot"))),
            year = clean(o.optString("year")),
            mediaType = clean(o.optString("mediaType")),
            subtitles = subs,
            streamHeaders = clean(o.optString("streamHeaders"))
        )
    }

    private fun errorResult(msg: String, log: String = "") = RunResult(error = msg, stderrLog = log)

    private fun isLocalProxyUrl(url: String?): Boolean {
        val l = url?.lowercase(Locale.ROOT) ?: return false
        return l.startsWith("http://127.0.0.1:") || l.startsWith("http://localhost:")
    }

    /**
     * Ensures `libpython.so` exists in `nativeLibraryDir` and `libpython.zip.so` is unpacked into [pyBase].
     * First delegates to `YoutubeDL.init(app)` (so yt-dlp and Kodi share one copy), then falls back to a
     * reflection-free ZIP+symlink extractor if `YoutubeDL.init` failed or left `pyBase/usr` missing.
     * Returns null on success or a user-facing diagnostic error string on failure.
     */
    private fun ensurePythonRuntime(app: Context, pythonBin: File, pyBase: File): String? = synchronized(pythonInitLock) {
        if (!pythonBin.isFile) {
            return@synchronized "Bundled Python binary missing (${pythonBin.absolutePath}). Reinstall the matching ABI APK."
        }
        var initThrowable: Throwable? = null
        if (!File(pyBase, "usr/lib").isDirectory) {
            try {
                YoutubeDL.getInstance().init(app)
            } catch (t: Throwable) {
                initThrowable = t
            }
        }
        if (File(pyBase, "usr/lib").isDirectory) return@synchronized null

        val zipFile = File(app.applicationInfo.nativeLibraryDir, "libpython.zip.so")
        if (!zipFile.isFile) {
            val detail = initThrowable?.let { " (${it.javaClass.simpleName}: ${it.message})" }.orEmpty()
            return@synchronized "Bundled Python stdlib archive missing (${zipFile.absolutePath})$detail."
        }
        try {
            extractUnixZip(zipFile, pyBase)
        } catch (t: Throwable) {
            val first = initThrowable?.let { "${it.javaClass.simpleName}: ${it.message}" }
            val second = "${t.javaClass.simpleName}: ${t.message}"
            return@synchronized "Failed to unpack Python 3 runtime: " + listOfNotNull(first, second).joinToString(" / ")
        }
        if (!File(pyBase, "usr/lib").isDirectory) {
            return@synchronized "Python 3 runtime unpacked without usr/lib in ${pyBase.absolutePath}."
        }
        return@synchronized null
    }

    /**
     * Reflection-free ZIP extractor that preserves Unix symlinks (from the ZIP central directory's external
     * file attributes) using `android.system.Os.symlink`, falling back to copying symlink targets when needed.
     */
    internal fun extractUnixZip(zipFile: File, targetDir: File) {
        val raw = zipFile.readBytes()
        val symlinkNames = parseZipSymlinkEntries(raw)
        if (targetDir.exists()) targetDir.deleteRecursively()
        targetDir.mkdirs()
        val baseCanonical = targetDir.canonicalFile
        val pendingSymlinks = ArrayList<Pair<File, String>>()
        val buf = ByteArray(16 * 1024)
        var entries = 0
        var totalOut = 0L
        ZipInputStream(ByteArrayInputStream(raw)).use { zis ->
            while (entries++ < 16000) {
                val e = zis.nextEntry ?: break
                val name = e.name.replace('\\', '/')
                if (name.isBlank() || name.startsWith("/") || ".." in name) continue
                val dest = File(baseCanonical, name)
                if (!dest.canonicalPath.startsWith(baseCanonical.path + File.separator) && dest.canonicalPath != baseCanonical.path) {
                    continue
                }
                when {
                    e.isDirectory -> dest.mkdirs()
                    name in symlinkNames -> {
                        val target = readCappedBytes(zis, 4096).toString(Charsets.UTF_8).trim()
                        if (target.isNotEmpty() && !target.startsWith("/")) {
                            val resolved = File(dest.parentFile ?: baseCanonical, target).canonicalFile
                            if (resolved.path.startsWith(baseCanonical.path + File.separator)) {
                                pendingSymlinks += dest to target
                            }
                        }
                    }
                    else -> {
                        dest.parentFile?.mkdirs()
                        dest.outputStream().use { out ->
                            while (true) {
                                val n = zis.read(buf)
                                if (n < 0) break
                                totalOut += n
                                if (totalOut > 256L * 1024 * 1024) throw IOException("Uncompressed Python archive exceeds limit")
                                out.write(buf, 0, n)
                            }
                        }
                        if (name.contains(".so")) dest.setExecutable(true, false)
                    }
                }
            }
        }
        for ((linkFile, target) in pendingSymlinks) {
            linkFile.parentFile?.mkdirs()
            if (linkFile.exists()) linkFile.delete()
            val linked = runCatching {
                android.system.Os.symlink(target, linkFile.absolutePath)
                true
            }.getOrDefault(false)
            if (!linked) {
                val resolved = File(linkFile.parentFile, target)
                if (resolved.isFile) resolved.copyTo(linkFile, overwrite = true)
            }
        }
    }

    /** Reads the ZIP central directory to identify Unix symlink entries (`(extAttr >>> 16) & 0170000 == 0120000`). */
    internal fun parseZipSymlinkEntries(zipBytes: ByteArray): Set<String> {
        val symlinks = HashSet<String>()
        if (zipBytes.size < 22) return symlinks
        // Locate End of Central Directory signature 0x06054b50 scanning backwards from the end.
        var eocd = -1
        val minPos = maxOf(0, zipBytes.size - 65557)
        for (i in zipBytes.size - 22 downTo minPos) {
            if (zipBytes[i] == 0x50.toByte() && zipBytes[i + 1] == 0x4b.toByte() &&
                zipBytes[i + 2] == 0x05.toByte() && zipBytes[i + 3] == 0x06.toByte()
            ) {
                eocd = i
                break
            }
        }
        if (eocd < 0) return symlinks
        fun u16(off: Int): Int = (zipBytes[off].toInt() and 0xFF) or ((zipBytes[off + 1].toInt() and 0xFF) shl 8)
        fun u32(off: Int): Long =
            (zipBytes[off].toLong() and 0xFFL) or
                ((zipBytes[off + 1].toLong() and 0xFFL) shl 8) or
                ((zipBytes[off + 2].toLong() and 0xFFL) shl 16) or
                ((zipBytes[off + 3].toLong() and 0xFFL) shl 24)
        val cdSize = u32(eocd + 12).toInt()
        val cdOffset = u32(eocd + 16).toInt()
        if (cdOffset < 0 || cdSize <= 0 || cdOffset + cdSize > zipBytes.size) return symlinks
        var p = cdOffset
        val end = cdOffset + cdSize
        while (p + 46 <= end) {
            if (zipBytes[p] != 0x50.toByte() || zipBytes[p + 1] != 0x4b.toByte() ||
                zipBytes[p + 2] != 0x01.toByte() || zipBytes[p + 3] != 0x02.toByte()
            ) break
            val nameLen = u16(p + 28)
            val extraLen = u16(p + 30)
            val commentLen = u16(p + 32)
            val extAttr = u32(p + 38)
            if (p + 46 + nameLen > end) break
            val mode = ((extAttr ushr 16) and 0xF000L).toInt()
            if (mode == 0xA000) {
                val name = String(zipBytes, p + 46, nameLen, Charsets.UTF_8).replace('\\', '/')
                symlinks += name
            }
            p += 46 + nameLen + extraLen + commentLen
        }
        return symlinks
    }

    internal fun summarizePythonError(log: String): String {
        val lower = log.lowercase(Locale.ROOT)
        if ("cannot link executable" in lower || "couldn't map" in lower ||
            "deny_execute_app_data_file" in lower ||
            ("permission denied" in lower && (".so" in lower || "libpython" in lower || "segment" in lower))
        ) {
            return "Blocked by OS Exploit Protection (Dynamic Code Loading via storage). " +
                "On GrapheneOS: open App info → CosmiStream → Exploit protection → enable " +
                "\"Dynamic code loading via storage\", then tap Retry."
        }
        return log.lines().asReversed().firstOrNull { it.isNotBlank() }?.trim() ?: "Kodi plugin failed to run."
    }

    private fun readCappedBytes(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > maxBytes) throw IOException("Decompressed payload exceeds $maxBytes byte limit")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    internal fun isAllowedDownloadUrl(urlStr: String): Boolean {
        val u = runCatching { URL(urlStr) }.getOrNull() ?: return false
        val scheme = u.protocol.lowercase(Locale.ROOT)
        if (scheme == "https") return true
        val host = u.host.lowercase(Locale.ROOT)
        return scheme == "http" && (host == "127.0.0.1" || host == "localhost")
    }

    private fun fetchXmlMaybeGzip(url: String): String {
        val raw = fetchBytes(url, MAX_XML_BYTES, "application/gzip, application/xml, text/xml, */*")
        return if (raw.size >= 2 && (raw[0].toInt() and 0xFF) == 0x1F && (raw[1].toInt() and 0xFF) == 0x8B) {
            GZIPInputStream(ByteArrayInputStream(raw)).use { readCappedBytes(it, MAX_XML_BYTES).toString(Charsets.UTF_8) }
        } else raw.toString(Charsets.UTF_8)
    }

    private fun fetchBytes(urlStr: String, maxBytes: Int, accept: String): ByteArray {
        var current = urlStr
        for (hop in 0 until 6) {
            if (!isAllowedDownloadUrl(current)) throw IOException("Refusing non-HTTPS add-on download URL: $current")
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", BROWSER_UA)
                setRequestProperty("Accept", accept)
            }
            try {
                val code = conn.responseCode
                if (code in 301..308) {
                    val loc = conn.getHeaderField("Location") ?: throw IOException("Redirect without Location")
                    current = URL(URL(current), loc).toString()
                    continue
                }
                if (code !in 200..299) throw IOException("HTTP $code for $current")
                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (out.size() + n > maxBytes) throw IOException("Response exceeds size limit")
                        out.write(buf, 0, n)
                    }
                    return out.toByteArray()
                }
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Too many redirects for $urlStr")
    }

    private fun readAddonXmlFromZip(zipFile: File): String? {
        var best: String? = null
        var bestDepth = Int.MAX_VALUE
        zipFile.inputStream().use { fis ->
            ZipInputStream(fis).use { zis ->
                var seen = 0
                while (seen++ < 2000) {
                    val e = zis.nextEntry ?: break
                    if (e.isDirectory) continue
                    val name = e.name.replace('\\', '/')
                    val lower = name.lowercase(Locale.ROOT)
                    if (lower == "addon.xml" || lower.endsWith("/addon.xml")) {
                        val depth = name.split('/').size
                        if (depth <= 4 && depth < bestDepth) {
                            bestDepth = depth
                            best = readCappedBytes(zis, 2 * 1024 * 1024).toString(Charsets.UTF_8)
                            if (depth <= 2) break
                        }
                    }
                }
            }
        }
        return best
    }

    private fun parseRequires(xml: String): List<String> {
        val out = ArrayList<String>()
        for (im in IMPORT_RE.findAll(xml)) {
            val dep = clean(parseAttrs(im.groupValues[1])["addon"])
            if (dep.isNotEmpty() && dep !in out) out += dep
        }
        return out
    }

    private fun parseAttrs(tagBody: String?): Map<String, String> {
        val attrs = LinkedHashMap<String, String>()
        if (tagBody == null) return attrs
        for (am in XML_ATTR_RE.findAll(tagBody)) {
            val raw = am.groupValues[2].ifEmpty { am.groupValues[3] }
            attrs[am.groupValues[1]] = unescapeXml(raw)
        }
        return attrs
    }

    private fun parseMinVersionRank(v: String?): Int {
        if (v.isNullOrBlank()) return 0
        var rank = 0
        for (part in v.trim().split(".").take(3)) {
            rank = rank * 1000 + (part.replace(Regex("[^0-9]"), "").toIntOrNull() ?: 0)
        }
        return rank
    }

    private fun firstGroup(s: String, vararg patterns: Regex): String {
        for (p in patterns) {
            val g = p.find(s)?.groupValues?.getOrNull(1)?.let { unescapeXml(it).trim() }.orEmpty()
            if (g.isNotEmpty()) return g
        }
        return ""
    }

    private fun unescapeXml(s: String): String = s
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")

    private fun clean(s: String?): String = s?.trim().orEmpty()

    private fun urlDecode(s: String): String = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

    private fun isSearchLabel(label: String, isSeries: Boolean): Boolean {
        val n = norm(label)
        if (n.isEmpty()) return false
        val hasSearch = n == "ara" || n == "arama" || n == "arat" || n == "bul" || n == "search"
            || " ara" in n || n.startsWith("ara ") || "arama" in n || "arat" in n
            || "bul" in n || "sorgu" in n || "search" in n || "find" in n
        if (!hasSearch) return false
        if (isSeries && "film" in n && "dizi" !in n) return false
        if (!isSeries && "dizi" in n && "film" !in n) return false
        return true
    }

    private fun matchesCategoryLabel(label: String, isSeries: Boolean): Boolean {
        val n = norm(label)
        return if (isSeries) "dizi" in n || "series" in n || "tv show" in n else "film" in n || "movie" in n
    }

    private fun isVipLockNotice(s: String): Boolean {
        val n = norm(s)
        return "vip olmaniz" in n || "vip uye" in n || "foruma bakabilirsiniz" in n
            || ("vip" in n && ("gerekiyor" in n || "ozelligi" in n))
    }

    private fun isMetaNoise(label: String): Boolean {
        val n = norm(label)
        return isVipLockNotice(label) || "fragman" in n || "trailer" in n || "favori" in n || "ayar" in n
    }

    private fun buildSearchQueries(title: String): List<String> {
        val out = LinkedHashSet<String>()
        val trimmed = title.trim()
        if (trimmed.isNotEmpty()) out += trimmed
        val colon = trimmed.indexOf(':')
        if (colon > 2) {
            var before = trimmed.substring(0, colon).trim()
            val after = trimmed.substring(colon + 1).trim()
            if (before.lowercase(Locale.ROOT).startsWith("the ")) before = before.substring(4).trim()
            if (before.length >= 3) out += before
            if (after.length >= 4) out += after
        } else if (trimmed.lowercase(Locale.ROOT).startsWith("the ") && trimmed.length > 6) {
            out += trimmed.substring(4).trim()
        }
        return out.toList()
    }

    private fun rankTitleMatches(items: List<PluginItem>, title: String, year: String): List<PluginItem> {
        val target = norm(title)
        val shortTarget = if (':' in title) norm(title.substringBefore(':')) else target
        val targetWords = target.split(Regex("\\s+"))
        val scored = ArrayList<Pair<PluginItem, Int>>()
        for (pi in items) {
            val nl = norm(pi.label)
            if (nl.isEmpty() || isVipLockNotice(pi.label) || isVipLockNotice(pi.plot)
                || isSearchLabel(pi.label, false) || isSearchLabel(pi.label, true)
            ) continue
            var score = 0
            when {
                nl == target || (shortTarget.isNotEmpty() && nl == shortTarget) -> score += 100
                nl.startsWith("$target ") || " $target " in nl || nl.endsWith(" $target") -> score += 80
                target in nl || (shortTarget.length >= 4 && shortTarget in nl) -> score += 70
                else -> {
                    var hits = 0; var meaningful = 0
                    for (w in targetWords) {
                        if (w.length >= 3 && w != "the" && w != "and") {
                            meaningful++
                            if (w in nl) hits++
                        }
                    }
                    if (meaningful > 0 && hits == meaningful) score += 60
                    else if (meaningful >= 2 && hits * 2 >= meaningful) score += 40
                }
            }
            if (year.length >= 4 && (year.substring(0, 4) in nl || (pi.year.isNotEmpty() && year.startsWith(pi.year)))) {
                score += if (score > 0) 20 else 40
            }
            if (score >= 40) scored += pi to score
        }
        return scored.sortedByDescending { it.second }.map { it.first }
    }

    private fun findMatchingSeason(items: List<PluginItem>, season: Int): PluginItem? {
        val re = Regex("""(?:^|\b)(?:sezon\s*0?$season|0?$season\.?\s*sezon|season\s*0?$season|s0?$season)(?:\b|$)""", RegexOption.IGNORE_CASE)
        return items.firstOrNull { re.containsMatchIn(norm(it.label)) }
    }

    private fun findMatchingEpisode(items: List<PluginItem>, season: Int, episode: Int): PluginItem? {
        val s2 = "%02d".format(Locale.ROOT, season)
        val e2 = "%02d".format(Locale.ROOT, episode)
        val exact = Regex("""(?:s0?$season\s*e0?$episode\b|${season}x0?$episode\b|0?$season\.?\s*sezon\s*0?$episode\.?\s*bolum)""", RegexOption.IGNORE_CASE)
        items.firstOrNull { exact.containsMatchIn(norm(it.label)) }?.let { return it }
        val epOnly = Regex("""(?:^|\b)(?:0?$episode\.?\s*bolum|bolum\s*0?$episode|episode\s*0?$episode|ep\.?\s*0?$episode|e$e2)(?:\b|$)""", RegexOption.IGNORE_CASE)
        items.firstOrNull { epOnly.containsMatchIn(norm(it.label)) }?.let { return it }
        val token = "s${s2}e${e2}"
        return items.firstOrNull { token in norm(it.label2) || token in norm(it.url) }
    }

    private fun norm(s: String?): String {
        if (s.isNullOrEmpty()) return ""
        return s.lowercase(Locale.ROOT)
            .replace('ı', 'i').replace('İ', 'i').replace('ğ', 'g').replace('ü', 'u')
            .replace('ş', 's').replace('ö', 'o').replace('ç', 'c')
            .replace(Regex("[^a-z0-9]+"), " ").trim()
    }

    // ---------- Embedded Python 3 Kodi API Shim ----------

    @Synchronized
    private fun ensureShim(ctx: Context) = writeShim(shimDir(ctx))

    /**
     * Checked before every run: add-on code can write here, and whatever it leaves (an edited xbmc.py, a
     * sitecustomize.py, cached bytecode) would load into every other add-on.
     */
    internal fun writeShim(dir: File) {
        val files = mapOf(
            "_cosmi_state.py" to PY_STATE, "xbmc.py" to PY_XBMC, "xbmcgui.py" to PY_XBMCGUI,
            "xbmcplugin.py" to PY_XBMCPLUGIN, "xbmcaddon.py" to PY_XBMCADDON, "xbmcvfs.py" to PY_XBMCVFS,
            "imp.py" to PY_IMP_COMPAT, "cgi.py" to PY_CGI_COMPAT, "_cosmi_runner.py" to PY_RUNNER
        )
        if (Files.isSymbolicLink(dir.toPath())) Files.delete(dir.toPath())
        dir.mkdirs()
        for (other in dir.listFiles().orEmpty()) if (other.name !in files) deleteTree(other)
        for ((name, text) in files) {
            val file = File(dir, name)
            val bytes = text.toByteArray(Charsets.UTF_8)
            val path = file.toPath()
            if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && file.readBytes().contentEquals(bytes)) continue
            deleteTree(file)
            // Renamed into place: a run going on never reads half a file.
            val tmp = File(dir, ".$name")
            tmp.writeBytes(bytes)
            Files.move(tmp.toPath(), path, StandardCopyOption.ATOMIC_MOVE)
        }
    }

    private const val PY_STATE = """
import json, os, sys

ITEMS = []
RESOLVED = None
REDIRECT = ""
INPUT_REQ = None
SELECT_REQ = None
NOTICES = []
ERROR = ""

class NeedsPrompt(BaseException):
    pass

def runtime_dir():
    return os.environ.get("COSMI_RUNTIME_DIR", ".")

def translate_path(path):
    if not path:
        return ""
    rt = runtime_dir()
    p = str(path).replace("\\", "/")
    pl = p.lower()
    mapping = [
        ("special://home/", rt + "/"),
        ("special://home", rt),
        ("special://profile/", os.path.join(rt, "userdata") + "/"),
        ("special://profile", os.path.join(rt, "userdata")),
        ("special://userdata/", os.path.join(rt, "userdata") + "/"),
        ("special://userdata", os.path.join(rt, "userdata")),
        ("special://masterprofile/", os.path.join(rt, "userdata") + "/"),
        ("special://temp/", os.path.join(rt, "temp") + "/"),
        ("special://temp", os.path.join(rt, "temp")),
        ("special://xbmc/", rt + "/"),
        ("special://xbmcbin/", rt + "/"),
        ("special://logpath/", os.path.join(rt, "temp") + "/"),
    ]
    for k, v in mapping:
        if pl.startswith(k):
            return v + p[len(k):]
    return p

def item_to_dict(url, listitem, is_folder=False):
    art = getattr(listitem, "_art", {}) if listitem is not None else {}
    info = getattr(listitem, "_info", {}) if listitem is not None else {}
    props = getattr(listitem, "_props", {}) if listitem is not None else {}
    subs = getattr(listitem, "_subs", []) if listitem is not None else []
    label = getattr(listitem, "_label", "") if listitem is not None else ""
    label2 = getattr(listitem, "_label2", "") if listitem is not None else ""
    path = getattr(listitem, "_path", "") if listitem is not None else ""
    final_url = str(url or path or "")
    if final_url.lower().startswith("special://"):
        final_url = translate_path(final_url)
    thumb = art.get("thumb") or art.get("poster") or art.get("icon") or art.get("landscape") or ""
    fanart = art.get("fanart") or art.get("banner") or ""
    playable = str(props.get("isplayable", "")).lower() in ("true", "1", "yes")
    hdr_parts = []
    for hk in ("inputstream.adaptive.stream_headers", "inputstream.adaptive.manifest_headers"):
        hv = props.get(hk)
        if hv:
            hdr_parts.append(str(hv))
    return {
        "label": str(label or info.get("title") or final_url),
        "label2": str(label2 or ""),
        "url": final_url,
        "folder": bool(is_folder),
        "playable": bool(playable),
        "thumb": str(thumb),
        "fanart": str(fanart),
        "plot": str(info.get("plot") or info.get("plotoutline") or ""),
        "year": str(info.get("year") or ""),
        "mediaType": str(info.get("mediatype") or ""),
        "subtitles": [str(s) for s in subs if s],
        "streamHeaders": "&".join(hdr_parts),
    }

def flush():
    out = os.environ.get("COSMI_RESULTS_FILE")
    if not out:
        return
    data = {
        "items": ITEMS,
        "resolved": RESOLVED,
        "redirect": REDIRECT,
        "inputHeading": INPUT_REQ[0] if INPUT_REQ else "",
        "inputDefault": INPUT_REQ[1] if INPUT_REQ else "",
        "selectHeading": SELECT_REQ[0] if SELECT_REQ else "",
        "selectOptions": SELECT_REQ[1] if SELECT_REQ else [],
        "notices": NOTICES,
        "error": ERROR,
    }
    tmp = out + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(data, f, ensure_ascii=False)
    os.replace(tmp, out)
"""

    private const val PY_XBMC = """
import os, re, sys, time
import _cosmi_state as _st

LOGDEBUG = 0
LOGINFO = 1
LOGNOTICE = 1
LOGWARNING = 2
LOGERROR = 3
LOGFATAL = 4
LOGNONE = 5
ISO_639_1 = 0
ISO_639_2 = 1
ENGLISH_NAME = 2
PLAYER_CORE_AUTO = 0
PLAYLIST_MUSIC = 0
PLAYLIST_VIDEO = 1

def log(msg, level=LOGINFO):
    try:
        sys.stderr.write(f"[xbmc:{level}] {msg}\n")
    except Exception:
        pass

def translatePath(path):
    return _st.translate_path(path)

def getInfoLabel(label):
    l = str(label or "").lower()
    if "buildversion" in l:
        return "21.0 (21.0.0) CosmiStream"
    if "language" in l:
        return "English"
    if "folderpath" in l:
        return os.environ.get("COSMI_PLUGIN_URL", "")
    return ""

def getCondVisibility(cond):
    c = str(cond or "").lower()
    if "platform.android" in c or "platform.linux" in c:
        return True
    if "hasaddon(" in c:
        m = re.search(r"hasaddon\(([^)]+)\)", c)
        if m:
            aid = m.group(1).strip("'\" ")
            return os.path.isdir(os.path.join(_st.runtime_dir(), "addons", aid))
    return False

def getLanguage(format=ENGLISH_NAME, region=False):
    if format == ISO_639_1:
        return "en"
    if format == ISO_639_2:
        return "eng"
    return "English"

def sleep(ms):
    try:
        time.sleep(min(max(int(ms), 0), 2000) / 1000.0)
    except Exception:
        pass

def executebuiltin(cmd, wait=False):
    s = str(cmd or "").strip()
    m = re.match(r"(?i)(?:Container\.Update|RunPlugin|ActivateWindow|PlayMedia)\((.*)\)", s)
    if m:
        inner = m.group(1).strip()
        pm = re.search(r"(plugin://[^,'\"\s)]+|https?://[^,'\"\s)]+)", inner)
        if pm:
            target = pm.group(1)
            if s.lower().startswith("playmedia"):
                _st.RESOLVED = _st.item_to_dict(target, None, False)
            else:
                _st.REDIRECT = target

def executeJSONRPC(cmd):
    return '{"jsonrpc":"2.0","id":1,"result":{}}'

def getSkinDir():
    return "skin.estuary"

def getLocalizedString(id):
    return str(id)

class Monitor:
    def abortRequested(self):
        return False
    def waitForAbort(self, timeout=0):
        return False

class PlayList:
    def __init__(self, playlist_type=PLAYLIST_VIDEO):
        self._items = []
        self._type = playlist_type
    def clear(self):
        self._items.clear()
    def add(self, url, listitem=None, index=-1):
        self._items.append((url, listitem))
    def size(self):
        return len(self._items)
    def getposition(self):
        return 0

class Player:
    def __init__(self, *args, **kwargs):
        pass
    def play(self, item="", listitem=None, windowed=False, startpos=-1):
        if isinstance(item, PlayList) and item._items:
            u, li = item._items[0]
            _st.RESOLVED = _st.item_to_dict(u, li, False)
        elif item:
            _st.RESOLVED = _st.item_to_dict(str(item), listitem, False)
        elif listitem is not None:
            _st.RESOLVED = _st.item_to_dict(getattr(listitem, "_path", ""), listitem, False)
    def isPlaying(self):
        return False
    def isPlayingVideo(self):
        return False
    def stop(self):
        pass
    def setSubtitles(self, path):
        if _st.RESOLVED and path:
            _st.RESOLVED.setdefault("subtitles", []).append(str(path))

class Keyboard:
    def __init__(self, default="", heading="", hidden=False):
        self._default = str(default or "")
        self._heading = str(heading or "Search")
        self._text = self._default
        self._confirmed = False
    def setDefault(self, default):
        self._default = str(default or "")
    def setHeading(self, heading):
        self._heading = str(heading or "Search")
    def setHiddenInput(self, hidden):
        pass
    def doModal(self, autoclose=0):
        q = os.environ.get("COSMI_SEARCH_QUERY")
        if q is not None:
            self._text = q
            self._confirmed = bool(q.strip())
        else:
            _st.INPUT_REQ = (self._heading, self._default)
            raise _st.NeedsPrompt()
    def isConfirmed(self):
        return self._confirmed
    def getText(self):
        return self._text

def __getattr__(name):
    return 0
"""

    private const val PY_XBMCGUI = """
import os
import _cosmi_state as _st

INPUT_ALPHANUM = 0
INPUT_NUMERIC = 1
INPUT_DATE = 2
INPUT_TIME = 3
INPUT_IPADDRESS = 4
INPUT_PASSWORD = 5
NOTIFICATION_INFO = "info"
NOTIFICATION_WARNING = "warning"
NOTIFICATION_ERROR = "error"

class InfoTagVideo:
    def __init__(self, info):
        self._info = info
    def setTitle(self, v): self._info["title"] = str(v or "")
    def setOriginalTitle(self, v): self._info.setdefault("title", str(v or ""))
    def setPlot(self, v): self._info["plot"] = str(v or "")
    def setPlotOutline(self, v): self._info["plotoutline"] = str(v or "")
    def setYear(self, v): self._info["year"] = str(v or "")
    def setMediaType(self, v): self._info["mediatype"] = str(v or "")
    def setGenres(self, v): self._info["genre"] = ", ".join(v) if isinstance(v, (list, tuple)) else str(v or "")
    def setRating(self, v, *a, **kw): self._info["rating"] = str(v or "")
    def setDuration(self, v): self._info["duration"] = str(v or "")
    def setSeason(self, v): self._info["season"] = str(v or "")
    def setEpisode(self, v): self._info["episode"] = str(v or "")
    def setPremiered(self, v): self._info["premiered"] = str(v or "")
    def setTagLine(self, v): self._info["tagline"] = str(v or "")
    def setIMDBNumber(self, v): self._info["imdbnumber"] = str(v or "")
    def __getattr__(self, name):
        return lambda *args, **kwargs: None

class ListItem:
    def __init__(self, label="", label2="", path="", offscreen=False, iconImage="", thumbnailImage=""):
        self._label = str(label or "")
        self._label2 = str(label2 or "")
        self._path = str(path or "")
        self._art = {}
        if iconImage:
            self._art["icon"] = str(iconImage)
        if thumbnailImage:
            self._art["thumb"] = str(thumbnailImage)
        self._info = {}
        self._props = {}
        self._subs = []
    def setLabel(self, label): self._label = str(label or "")
    def getLabel(self): return self._label
    def setLabel2(self, label2): self._label2 = str(label2 or "")
    def getLabel2(self): return self._label2
    def setPath(self, path): self._path = str(path or "")
    def getPath(self): return self._path
    def setArt(self, values):
        if isinstance(values, dict):
            for k, v in values.items():
                if v:
                    self._art[str(k).lower()] = str(v)
    def getArt(self, key): return self._art.get(str(key).lower(), "")
    def setInfo(self, type, infoLabels):
        if isinstance(infoLabels, dict):
            for k, v in infoLabels.items():
                self._info[str(k).lower()] = v
    def setProperty(self, key, value):
        self._props[str(key).lower()] = str(value)
    def setProperties(self, values):
        if isinstance(values, dict):
            for k, v in values.items():
                self._props[str(k).lower()] = str(v)
    def getProperty(self, key):
        return self._props.get(str(key).lower(), "")
    def setSubtitles(self, subtitleFiles):
        if isinstance(subtitleFiles, (list, tuple)):
            self._subs = [str(x) for x in subtitleFiles if x]
    def setMimeType(self, mimetype): self._props["mimetype"] = str(mimetype or "")
    def setContentLookup(self, enable): pass
    def addStreamInfo(self, cType, dictionary): pass
    def addContextMenuItems(self, items, replaceItems=False): pass
    def getVideoInfoTag(self): return InfoTagVideo(self._info)
    def getMusicInfoTag(self): return InfoTagVideo(self._info)
    def __getattr__(self, name):
        return lambda *args, **kwargs: None

class Dialog:
    def ok(self, heading, message="", *args):
        _st.NOTICES.append(f"{heading}: {message}" if message else str(heading))
        return True
    def notification(self, heading, message, icon="", time=5000, sound=True):
        _st.NOTICES.append(f"{heading}: {message}" if message else str(heading))
    def yesno(self, heading, message="", *args, **kwargs):
        return True
    def input(self, heading, defaultt="", type=INPUT_ALPHANUM, option=0, autoclose=0):
        q = os.environ.get("COSMI_SEARCH_QUERY")
        if q is not None:
            return q
        _st.INPUT_REQ = (str(heading or "Input"), str(defaultt or ""))
        raise _st.NeedsPrompt()
    def select(self, heading, list, autoclose=0, preselect=-1, useDetails=False):
        opts = [x.getLabel() if hasattr(x, "getLabel") else str(x) for x in (list or [])]
        if not opts:
            return -1
        sel = os.environ.get("COSMI_SELECT_INDEX")
        if sel is not None and sel != "":
            try:
                idx = int(sel)
                if 0 <= idx < len(opts):
                    return idx
            except ValueError:
                pass
        _st.SELECT_REQ = (str(heading or "Choose"), opts)
        raise _st.NeedsPrompt()
    def multiselect(self, heading, options, *args, **kwargs):
        return []
    def textviewer(self, heading, text, *args, **kwargs):
        _st.NOTICES.append(f"{heading}: {str(text)[:240]}")
    def browse(self, *args, **kwargs):
        return ""
    def __getattr__(self, name):
        return lambda *args, **kwargs: None

class DialogProgress:
    def create(self, *args, **kwargs): pass
    def update(self, *args, **kwargs): pass
    def iscanceled(self): return False
    def close(self): pass

class DialogProgressBG(DialogProgress):
    pass

class Window:
    _PROPS = {}
    def __init__(self, existingWindowId=-1):
        self._id = existingWindowId
    def getProperty(self, key): return self._PROPS.get((self._id, str(key)), "")
    def setProperty(self, key, val): self._PROPS[(self._id, str(key))] = str(val)
    def clearProperty(self, key): self._PROPS.pop((self._id, str(key)), None)
    def __getattr__(self, name):
        return lambda *args, **kwargs: None

class WindowDialog(Window):
    pass

class WindowXML(Window):
    pass

class WindowXMLDialog(Window):
    pass

def getCurrentWindowId():
    return 10025

def __getattr__(name):
    return 0
"""

    private const val PY_XBMCPLUGIN = """
import _cosmi_state as _st

def addDirectoryItem(handle, url, listitem, isFolder=False, totalItems=0):
    _st.ITEMS.append(_st.item_to_dict(url, listitem, isFolder))
    return True

def addDirectoryItems(handle, items, totalItems=0):
    for entry in (items or []):
        url = entry[0] if len(entry) > 0 else ""
        li = entry[1] if len(entry) > 1 else None
        is_folder = entry[2] if len(entry) > 2 else False
        _st.ITEMS.append(_st.item_to_dict(url, li, is_folder))
    return True

def endOfDirectory(handle, succeeded=True, updateListing=False, cacheToDisc=True):
    pass

def setResolvedUrl(handle, succeeded, listitem):
    if succeeded and listitem is not None:
        _st.RESOLVED = _st.item_to_dict(getattr(listitem, "_path", ""), listitem, False)

def setContent(handle, content): pass
def addSortMethod(handle, sortMethod, *args, **kwargs): pass
def setPluginCategory(handle, category): pass
def setPluginFanart(handle, image, *args, **kwargs): pass
def setProperty(handle, key, value): pass

def __getattr__(name):
    return 0
"""

    private const val PY_XBMCADDON = """
import json, os, re
import xml.etree.ElementTree as ET
import _cosmi_state as _st

class Addon:
    def __init__(self, id=None):
        self._id = id or os.environ.get("COSMI_ADDON_ID", "")
        self._dir = os.path.join(_st.runtime_dir(), "addons", self._id)
        if not os.path.isdir(self._dir):
            alt = os.environ.get("COSMI_ADDON_DIR", "")
            if alt and (not id or id == os.environ.get("COSMI_ADDON_ID")):
                self._dir = alt
        self._profile = os.path.join(_st.runtime_dir(), "userdata", "addon_data", self._id)
        os.makedirs(self._profile, exist_ok=True)
        self._meta = self._load_meta()
        self._defaults = self._load_default_settings()
        self._settings = self._load_saved_settings()
        self._strings = None

    def _load_meta(self):
        meta = {"id": self._id, "name": self._id, "version": "1.0.0", "author": "", "summary": "", "description": ""}
        xml_path = os.path.join(self._dir, "addon.xml")
        if os.path.isfile(xml_path):
            try:
                root = ET.parse(xml_path).getroot()
                meta["id"] = root.attrib.get("id", meta["id"])
                meta["name"] = root.attrib.get("name", meta["name"])
                meta["version"] = root.attrib.get("version", meta["version"])
                meta["author"] = root.attrib.get("provider-name", "")
            except Exception:
                pass
        return meta

    def _load_default_settings(self):
        out = {}
        sp = os.path.join(self._dir, "resources", "settings.xml")
        if os.path.isfile(sp):
            try:
                txt = open(sp, "r", encoding="utf-8", errors="ignore").read()
                for m in re.finditer(r'<setting\s+([^>]+)>', txt, re.I):
                    attrs = dict(re.findall(r'([a-zA-Z0-9_-]+)\s*=\s*["\']([^"\']*)["\']', m.group(1)))
                    if "id" in attrs and "default" in attrs:
                        out[attrs["id"]] = attrs["default"]
            except Exception:
                pass
        return out

    def _settings_file(self):
        return os.path.join(self._profile, "settings.json")

    def _load_saved_settings(self):
        sf = self._settings_file()
        if os.path.isfile(sf):
            try:
                return json.load(open(sf, "r", encoding="utf-8"))
            except Exception:
                pass
        return {}

    def getAddonInfo(self, key):
        k = str(key or "").lower()
        if k == "path":
            return self._dir + "/"
        if k == "profile":
            return self._profile + "/"
        if k == "icon":
            for cand in ("icon.png", "resources/icon.png"):
                p = os.path.join(self._dir, cand)
                if os.path.isfile(p):
                    return p
            return ""
        if k == "fanart":
            for cand in ("fanart.jpg", "fanart.png", "resources/fanart.jpg"):
                p = os.path.join(self._dir, cand)
                if os.path.isfile(p):
                    return p
            return ""
        return self._meta.get(k, "")

    def getSetting(self, id):
        if id in self._settings:
            return str(self._settings[id])
        return str(self._defaults.get(id, ""))

    def getSettingBool(self, id):
        return self.getSetting(id).lower() in ("true", "1", "yes")

    def getSettingInt(self, id):
        try:
            return int(float(self.getSetting(id)))
        except Exception:
            return 0

    def getSettingNumber(self, id):
        try:
            return float(self.getSetting(id))
        except Exception:
            return 0.0

    def getSettingString(self, id):
        return self.getSetting(id)

    def setSetting(self, id, value):
        self._settings[str(id)] = str(value)
        try:
            json.dump(self._settings, open(self._settings_file(), "w", encoding="utf-8"))
        except Exception:
            pass

    def setSettingBool(self, id, value): self.setSetting(id, "true" if value else "false")
    def setSettingInt(self, id, value): self.setSetting(id, str(int(value)))
    def setSettingNumber(self, id, value): self.setSetting(id, str(float(value)))
    def setSettingString(self, id, value): self.setSetting(id, str(value))

    def getLocalizedString(self, id):
        if self._strings is None:
            self._strings = {}
            for rel in ("resources/language/resource.language.en_gb/strings.po",
                        "resources/language/English/strings.po"):
                p = os.path.join(self._dir, rel)
                if os.path.isfile(p):
                    try:
                        txt = open(p, "r", encoding="utf-8", errors="ignore").read()
                        for m in re.finditer(r'msgctxt\s+"#(\d+)"\s+msgid\s+"([^"]*)"', txt):
                            self._strings[int(m.group(1))] = m.group(2)
                    except Exception:
                        pass
                    break
        return self._strings.get(int(id), str(id))

    def openSettings(self):
        pass
"""

    private const val PY_XBMCVFS = """
import os, shutil
import _cosmi_state as _st

def translatePath(path):
    return _st.translate_path(path)

def exists(path):
    return os.path.exists(translatePath(path))

def mkdir(path):
    try:
        os.makedirs(translatePath(path), exist_ok=True)
        return True
    except Exception:
        return False

def mkdirs(path):
    try:
        os.makedirs(translatePath(path), exist_ok=True)
        return True
    except Exception:
        return False

def delete(file):
    try:
        os.remove(translatePath(file))
        return True
    except Exception:
        return False

def rmdir(path, force=False):
    p = translatePath(path)
    try:
        if force:
            shutil.rmtree(p, ignore_errors=True)
        else:
            os.rmdir(p)
        return True
    except Exception:
        return False

def copy(src, dst):
    try:
        shutil.copy2(translatePath(src), translatePath(dst))
        return True
    except Exception:
        return False

def rename(src, dst):
    try:
        os.rename(translatePath(src), translatePath(dst))
        return True
    except Exception:
        return False

def listdir(path):
    p = translatePath(path)
    dirs, files = [], []
    if os.path.isdir(p):
        for entry in os.listdir(p):
            if os.path.isdir(os.path.join(p, entry)):
                dirs.append(entry)
            else:
                files.append(entry)
    return dirs, files

class Stat:
    def __init__(self, path):
        self._st = os.stat(translatePath(path))
    def st_size(self): return self._st.st_size
    def st_mtime(self): return int(self._st.st_mtime)

class File:
    def __init__(self, filepath, mode="r"):
        p = translatePath(filepath)
        if "w" in mode:
            os.makedirs(os.path.dirname(p) or ".", exist_ok=True)
        self._mode = "wb" if "w" in mode else "rb"
        self._f = open(p, self._mode)
    def read(self, numBytes=0):
        data = self._f.read(numBytes) if numBytes else self._f.read()
        return data.decode("utf-8", errors="ignore")
    def readBytes(self, numBytes=0):
        return self._f.read(numBytes) if numBytes else self._f.read()
    def write(self, data):
        b = data.encode("utf-8") if isinstance(data, str) else bytes(data)
        self._f.write(b)
        return True
    def size(self):
        pos = self._f.tell()
        self._f.seek(0, os.SEEK_END)
        sz = self._f.tell()
        self._f.seek(pos)
        return sz
    def seek(self, offset, whence=0):
        return self._f.seek(offset, whence)
    def close(self):
        self._f.close()
    def __enter__(self): return self
    def __exit__(self, *args): self.close()
"""

    private const val PY_IMP_COMPAT = """
import importlib.util, sys, types

def new_module(name):
    return types.ModuleType(name)

def load_source(name, pathname):
    spec = importlib.util.spec_from_file_location(name, pathname)
    mod = importlib.util.module_from_spec(spec)
    sys.modules[name] = mod
    spec.loader.exec_module(mod)
    return mod
"""

    private const val PY_CGI_COMPAT = """
import html
from urllib.parse import parse_qs, parse_qsl

def escape(s, quote=False):
    return html.escape(s, quote=quote)

def parse_header(line):
    parts = [p.strip() for p in str(line or "").split(";")]
    key = parts[0].lower() if parts else ""
    pdict = {}
    for p in parts[1:]:
        if "=" in p:
            k, v = p.split("=", 1)
            pdict[k.strip().lower()] = v.strip().strip('"')
    return key, pdict
"""

    private const val PY_RUNNER = """
import builtins, codecs, os, sys, traceback
from urllib.parse import urlsplit
import _cosmi_state as _st

def _install_runtime_dir_guards(rt):
    rt_abs = os.path.abspath(rt) + os.sep
    for sub in ("temp", "userdata", "addons", os.path.join("userdata", "addon_data", os.environ.get("COSMI_ADDON_ID", ""))):
        os.makedirs(os.path.join(rt, sub), exist_ok=True)

    _orig_open = builtins.open
    def _safe_open(file, mode="r", *args, **kwargs):
        if isinstance(file, (str, os.PathLike)) and any(c in str(mode) for c in ("w", "a", "x", "+")):
            fp = os.path.abspath(os.fspath(file))
            if fp.startswith(rt_abs):
                os.makedirs(os.path.dirname(fp), exist_ok=True)
        return _orig_open(file, mode, *args, **kwargs)
    builtins.open = _safe_open

    _orig_codecs_open = codecs.open
    def _safe_codecs_open(filename, mode="r", *args, **kwargs):
        if isinstance(filename, (str, os.PathLike)) and any(c in str(mode) for c in ("w", "a", "x", "+")):
            fp = os.path.abspath(os.fspath(filename))
            if fp.startswith(rt_abs):
                os.makedirs(os.path.dirname(fp), exist_ok=True)
        return _orig_codecs_open(filename, mode, *args, **kwargs)
    codecs.open = _safe_codecs_open

def main():
    _install_runtime_dir_guards(_st.runtime_dir())
    plugin_url = os.environ.get("COSMI_PLUGIN_URL", "")
    entry = os.environ.get("COSMI_ENTRY_SCRIPT", "")
    parts = urlsplit(plugin_url)
    base = f"{parts.scheme}://{parts.netloc}{parts.path}" if parts.scheme else plugin_url
    qs = f"?{parts.query}" if parts.query else ""
    sys.argv = [base, "1", qs, "resume:false"]
    try:
        with open(entry, "rb") as _f:
            _code = compile(_f.read(), entry, "exec")
        _ns = {"__name__": "__main__", "__file__": entry, "__package__": None, "__builtins__": builtins}
        exec(_code, _ns)
    except _st.NeedsPrompt:
        pass
    except SystemExit:
        pass
    except Exception as ex:
        _st.ERROR = f"{type(ex).__name__}: {ex}"
        traceback.print_exc(file=sys.stderr)
    finally:
        _st.flush()
        _res = _st.RESOLVED
        if isinstance(_res, dict):
            _u = str(_res.get("url") or "").lower()
            if _u.startswith("http://127.0.0.1:") or _u.startswith("http://localhost:"):
                import time
                try:
                    time.sleep(14400)
                except BaseException:
                    pass

if __name__ == "__main__":
    main()
"""
}
