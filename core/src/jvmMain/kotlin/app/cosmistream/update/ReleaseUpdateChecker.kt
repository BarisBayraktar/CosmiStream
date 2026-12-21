package app.cosmistream.update

import app.cosmistream.net.SafeHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Checks Forgejo/CodeFloe or GitHub Releases API for newer versions and downloads
 * verified HTTPS release assets atomically.
 */
class ReleaseUpdateChecker(
    latestReleaseApiUrl: String = DEFAULT_CODEFLOE_API_URL,
    private val http: HttpClient = SafeHttp.newClient()
) : UpdateChecker {

    private val apiUri: URI = SafeHttp.validateHttpUrl(latestReleaseApiUrl).also {
        require(it.scheme.equals("https", ignoreCase = true)) {
            "Update endpoint must use HTTPS"
        }
    }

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
            val release = parseRelease(res.body)
                ?: return UpdateCheckResult.Error("Invalid release response")
            if (!ReleaseAssetMatcher.isNewer(currentVersion, release.version)) {
                return UpdateCheckResult.UpToDate(currentVersion)
            }
            val asset = ReleaseAssetMatcher.selectAsset(release.assets, platform)
            UpdateCheckResult.UpdateAvailable(
                currentVersion = currentVersion,
                release = release,
                matchingAsset = asset
            )
        }.getOrElse { ex ->
            UpdateCheckResult.Error(ex.message ?: "Update check failed")
        }
    }

    suspend fun downloadAsset(
        asset: ReleaseAsset,
        destination: Path,
        maxBytes: Long = MAX_PACKAGE_BYTES,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit = { _, _ -> }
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
        val response = http.send(req, HttpResponse.BodyHandlers.ofInputStream())
        require(response.statusCode() in 200..299) {
            "Asset download HTTP ${response.statusCode()}"
        }
        val contentLength = response.headers().firstValueAsLong("Content-Length")
            .let { if (it.isPresent) it.asLong else asset.sizeBytes }

        destination.parent?.let { Files.createDirectories(it) }
        val tmp = destination.resolveSibling("${destination.fileName}.part")
        val digest = MessageDigest.getInstance("SHA-256")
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
                        digest.update(buf, 0, n)
                        output.write(buf, 0, n)
                        onProgress(total, contentLength)
                    }
                }
            }
            asset.sha256?.takeIf { it.isNotBlank() }?.let { expected ->
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                require(actual.equals(expected.trim(), ignoreCase = true)) {
                    "SHA-256 mismatch: expected $expected, got $actual"
                }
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
            // Not /releases/latest: that skips pre-releases, and CosmiStream's alphas are published as pre-releases.
            "https://codefloe.com/api/v1/repos/BarisBayraktar/CosmiStream/releases?limit=1"
        const val MAX_PACKAGE_BYTES: Long = 350L * 1024L * 1024L // 350 MiB

        /** Parses one release object, or the first (newest) entry of a release list. */
        internal fun parseRelease(json: String): ReleaseInfo? {
            val element = SafeHttp.json.parseToJsonElement(json)
            val root = (if (element is JsonArray) element.firstOrNull() else element) as? JsonObject ?: return null
            val tag = (root["tag_name"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() } ?: return null
            val version = tag.removePrefix("v").removePrefix("V")
            val title = (root["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: tag
            val notes = (root["body"] as? JsonPrimitive)?.contentOrNull ?: ""
            val htmlUrl = (root["html_url"] as? JsonPrimitive)?.contentOrNull ?: ""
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
                assets = assets
            )
        }
    }
}
