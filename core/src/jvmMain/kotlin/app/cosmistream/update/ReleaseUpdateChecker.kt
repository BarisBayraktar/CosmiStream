package app.cosmistream.update

import app.cosmistream.net.SafeHttp
import app.cosmistream.net.UrlPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration

/**
 * Checks Forgejo/CodeFloe or GitHub Releases API for newer versions and downloads release assets
 * atomically, refusing anything that is not covered by a valid signed `SHA256SUMS`.
 *
 * @param includePrereleases pre-releases are offered only when the user opted in (default: stable only).
 */
class ReleaseUpdateChecker(
    latestReleaseApiUrl: String = DEFAULT_CODEFLOE_API_URL,
    private val http: HttpClient = SafeHttp.newClient(),
    private val includePrereleases: Boolean = false
) : UpdateChecker {

    private val apiUri: URI = SafeHttp.validateHttpUrl(latestReleaseApiUrl).also {
        require(it.scheme.equals("https", ignoreCase = true)) {
            "Update endpoint must use HTTPS"
        }
    }

    /** `https://<host>/<owner>/<repo>/releases/download/` derived from the API URL, or null. */
    private val downloadPrefix: String? = releaseDownloadPrefix(apiUri)

    override suspend fun checkForUpdate(
        currentVersion: String,
        platform: UpdatePlatform
    ): UpdateCheckResult {
        return runCatching {
            val req = HttpRequest.newBuilder(apiUri)
                .timeout(SafeHttp.DEFAULT_REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("User-Agent", "CosmiStream/$currentVersion")
                .GET()
                .build()
            val res = SafeHttp.sendString(http, req, requireSuccess = false)
            if (res.statusCode == 404) {
                return UpdateCheckResult.UpToDate(currentVersion)
            }
            require(res.statusCode in 200..299) { "Update API HTTP ${res.statusCode}" }
            val release = parseRelease(res.body, includePrereleases)
                ?: return UpdateCheckResult.UpToDate(currentVersion)
            if (!ReleaseAssetMatcher.isNewer(currentVersion, release.version)) {
                return UpdateCheckResult.UpToDate(currentVersion)
            }
            val asset = ReleaseAssetMatcher.selectAsset(
                release.assets.filter { isPinnedAssetUrl(it.downloadUrl, release.tagName) },
                platform
            )
            UpdateCheckResult.UpdateAvailable(
                currentVersion = currentVersion,
                release = release,
                matchingAsset = asset
            )
        }.getOrElse { ex ->
            UpdateCheckResult.Error(ex.message ?: "Update check failed")
        }
    }

    /** True if [url] is a release download of this repository for [tagName]. */
    internal fun isPinnedAssetUrl(url: String, tagName: String): Boolean {
        val prefix = downloadPrefix ?: return false
        if (!url.startsWith(prefix)) return false
        val rest = url.removePrefix(prefix)
        val tag = rest.substringBefore('/')
        val name = rest.substringAfter('/', "")
        if (name.isEmpty() || name.contains('/') || name.contains('?') || name.contains('#')) return false
        val decodedTag = runCatching { java.net.URLDecoder.decode(tag, Charsets.UTF_8) }.getOrDefault(tag)
        return decodedTag == tagName
    }

    /**
     * Downloads [asset] of [release] to [destination] after verifying the release's signed
     * `SHA256SUMS`: the signature must verify with the embedded release key, the asset must be listed,
     * and the downloaded bytes must match. Any failure throws and leaves no file at [destination].
     */
    suspend fun downloadVerifiedAsset(
        release: ReleaseInfo,
        asset: ReleaseAsset,
        destination: Path,
        maxBytes: Long = MAX_PACKAGE_BYTES,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit = { _, _ -> }
    ): Path = withContext(Dispatchers.IO) {
        require(isPinnedAssetUrl(asset.downloadUrl, release.tagName)) {
            "Release asset is not hosted in this repository's releases"
        }
        val sumsAsset = release.assets.firstOrNull { it.name == UpdateSignature.SUMS_ASSET_NAME }
            ?: error("Release is not signed (SHA256SUMS missing); refusing to update")
        val sigAsset = release.assets.firstOrNull { it.name == UpdateSignature.SIG_ASSET_NAME }
            ?: error("Release is not signed (SHA256SUMS.sig missing); refusing to update")
        require(isPinnedAssetUrl(sumsAsset.downloadUrl, release.tagName) &&
            isPinnedAssetUrl(sigAsset.downloadUrl, release.tagName)) {
            "Release checksums are not hosted in this repository's releases"
        }
        val sums = fetchSmall(sumsAsset.downloadUrl, UpdateSignature.MAX_SUMS_BYTES)
        val sig = fetchSmall(sigAsset.downloadUrl, UpdateSignature.MAX_SIG_BYTES)
        val assetBaseName = asset.downloadUrl.substringAfterLast('/')
            .let { runCatching { java.net.URLDecoder.decode(it, Charsets.UTF_8) }.getOrDefault(it) }
        require(assetBaseName == asset.name) { "Asset name does not match its download URL" }
        val expected = UpdateSignature.expectedSha256(sums, sig, asset.name)
        download(asset, destination, maxBytes, expected, onProgress)
    }

    private suspend fun fetchSmall(url: String, maxBytes: Long): ByteArray {
        val uri = SafeHttp.validateHttpUrl(url)
        require(uri.scheme.equals("https", ignoreCase = true)) { "Release metadata must use HTTPS" }
        val req = HttpRequest.newBuilder(uri)
            .timeout(SafeHttp.DEFAULT_REQUEST_TIMEOUT)
            .header("User-Agent", "CosmiStream-Updater")
            .GET()
            .build()
        return SafeHttp.sendBytes(http, req, maxBytes = maxBytes, policy = UrlPolicy.PUBLIC).bytes
    }

    private suspend fun download(
        asset: ReleaseAsset,
        destination: Path,
        maxBytes: Long,
        expectedSha256: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit
    ): Path = withContext(Dispatchers.IO) {
        val uri = SafeHttp.validateHttpUrl(asset.downloadUrl)
        require(uri.scheme.equals("https", ignoreCase = true)) {
            "Release asset download must use HTTPS"
        }
        val req = HttpRequest.newBuilder(uri)
            .timeout(SafeHttp.DEFAULT_REQUEST_TIMEOUT)
            .header("User-Agent", "CosmiStream-Updater")
            .GET()
            .build()
        // Redirects (e.g. GitHub -> objects.githubusercontent.com) are followed under the public
        // SSRF policy; integrity comes from the signed checksum, not from the final host.
        val response = SafeHttp.send(http, req, UrlPolicy.PUBLIC)
        if (response.statusCode() !in 200..299) {
            runCatching { response.body().close() }
            error("Asset download HTTP ${response.statusCode()}")
        }
        val contentLength = response.headers().firstValueAsLong("Content-Length")
            .let { if (it.isPresent) it.asLong else asset.sizeBytes }

        destination.parent?.let { Files.createDirectories(it) }
        val tmp = destination.resolveSibling("${destination.fileName}.part")
        val digest = MessageDigest.getInstance("SHA-256")
        val deadline = System.nanoTime() + DOWNLOAD_DEADLINE.toNanos()
        try {
            response.body().use { input ->
                Files.newOutputStream(tmp).use { output ->
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) {
                            throw IllegalStateException("Download exceeded $maxBytes bytes limit")
                        }
                        if (System.nanoTime() - deadline > 0) {
                            throw java.io.IOException("Download did not finish in time")
                        }
                        digest.update(buf, 0, n)
                        output.write(buf, 0, n)
                        onProgress(total, contentLength)
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            require(UpdateSignature.hexEquals(actual, expectedSha256)) {
                "SHA-256 mismatch: expected $expectedSha256, got $actual"
            }
            Files.move(tmp, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            destination
        } catch (t: Throwable) {
            runCatching { Files.deleteIfExists(tmp) }
            throw t
        }
    }

    companion object {
        const val DEFAULT_CODEFLOE_API_URL: String =
            // The list endpoint (newest first) so stable/pre-release filtering happens client-side.
            "https://codefloe.com/api/v1/repos/BarisBayraktar/CosmiStream/releases?limit=20"
        const val MAX_PACKAGE_BYTES: Long = 350L * 1024L * 1024L // 350 MiB
        private val DOWNLOAD_DEADLINE: Duration = Duration.ofMinutes(30)

        private val FORGEJO_API_PATH = Regex("^/api/v1/repos/([A-Za-z0-9._-]+)/([A-Za-z0-9._-]+)/releases(?:/.*)?$")
        private val GITHUB_API_PATH = Regex("^/repos/([A-Za-z0-9._-]+)/([A-Za-z0-9._-]+)/releases(?:/.*)?$")

        /**
         * Maps a releases API URL to the only download prefix accepted for its assets:
         * Forgejo/Gitea `https://H/api/v1/repos/O/R/releases` -> `https://H/O/R/releases/download/`,
         * GitHub `https://api.github.com/repos/O/R/releases` -> `https://github.com/O/R/releases/download/`.
         */
        internal fun releaseDownloadPrefix(apiUri: URI): String? {
            if (!apiUri.scheme.equals("https", ignoreCase = true)) return null
            val host = apiUri.host?.lowercase() ?: return null
            if (apiUri.port != -1 && apiUri.port != 443) return null
            val path = apiUri.rawPath ?: return null
            if (host == "api.github.com") {
                val m = GITHUB_API_PATH.matchEntire(path) ?: return null
                return "https://github.com/${m.groupValues[1]}/${m.groupValues[2]}/releases/download/"
            }
            val m = FORGEJO_API_PATH.matchEntire(path) ?: return null
            return "https://$host/${m.groupValues[1]}/${m.groupValues[2]}/releases/download/"
        }

        /**
         * Parses one release object, or picks the newest eligible entry of a release list. Drafts are
         * skipped; pre-releases (forge flag or SemVer pre-release tag) only when [includePrereleases].
         */
        internal fun parseRelease(json: String, includePrereleases: Boolean = false): ReleaseInfo? {
            val element = SafeHttp.json.parseToJsonElement(json)
            val candidates = if (element is JsonArray) element.toList() else listOf(element)
            return candidates.asSequence()
                .mapNotNull { (it as? JsonObject)?.let(::parseReleaseObject) }
                .firstOrNull { includePrereleases || !it.prerelease }
        }

        private fun parseReleaseObject(root: JsonObject): ReleaseInfo? {
            if ((root["draft"] as? JsonPrimitive)?.booleanOrNull == true) return null
            val tag = (root["tag_name"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() } ?: return null
            val version = tag.removePrefix("v").removePrefix("V")
            val title = (root["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: tag
            val notes = (root["body"] as? JsonPrimitive)?.contentOrNull ?: ""
            val htmlUrl = (root["html_url"] as? JsonPrimitive)?.contentOrNull ?: ""
            val flaggedPre = (root["prerelease"] as? JsonPrimitive)?.booleanOrNull == true
            val semverPre = SemVer.parse(version)?.preRelease != null
            val assetsArr = root["assets"] as? JsonArray
            val assets = assetsArr?.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val name = (obj["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val url = (obj["browser_download_url"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val size = (obj["size"] as? JsonPrimitive)?.longOrNull
                ReleaseAsset(name = name, downloadUrl = url, sizeBytes = size)
            } ?: emptyList()
            return ReleaseInfo(
                version = version,
                tagName = tag,
                title = title,
                notes = notes,
                htmlUrl = htmlUrl,
                assets = assets,
                prerelease = flaggedPre || semverPre
            )
        }
    }
}
