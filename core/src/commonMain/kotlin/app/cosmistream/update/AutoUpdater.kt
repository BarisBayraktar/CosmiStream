package app.cosmistream.update

data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null
) : Comparable<SemVer> {

    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        if (preRelease == other.preRelease) return 0
        // Stable release (preRelease == null) is newer than any pre-release of the same version
        if (preRelease == null) return 1
        if (other.preRelease == null) return -1
        return comparePreRelease(preRelease, other.preRelease)
    }

    /**
     * SemVer 2.0 pre-release precedence: dot-separated identifiers compared left to right, numeric ones
     * numerically and below alphanumeric ones; a shorter list that is a prefix of a longer one sorts first
     * (alpha < alpha.1 < alpha.2 < alpha.10 < beta).
     */
    private fun comparePreRelease(a: String, b: String): Int {
        val x = a.split('.')
        val y = b.split('.')
        for (i in 0 until minOf(x.size, y.size)) {
            val nx = x[i].toLongOrNull()
            val ny = y[i].toLongOrNull()
            val c = when {
                nx != null && ny != null -> nx.compareTo(ny)
                nx != null -> -1
                ny != null -> 1
                else -> x[i].compareTo(y[i])
            }
            if (c != 0) return c
        }
        return x.size.compareTo(y.size)
    }

    override fun toString(): String =
        if (preRelease != null) "$major.$minor.$patch-$preRelease" else "$major.$minor.$patch"

    companion object {
        private val REGEX = Regex("""^v?(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?$""")

        fun parse(raw: String): SemVer? {
            val match = REGEX.matchEntire(raw.trim()) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].toIntOrNull() ?: return null
            val pre = match.groupValues[4].takeIf { it.isNotEmpty() }
            return SemVer(major, minor, patch, pre)
        }
    }
}

enum class UpdatePlatform {
    LINUX_APPIMAGE,
    LINUX_FLATPAK,
    ANDROID_APK
}

data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long? = null,
    val sha256: String? = null
)

data class ReleaseInfo(
    val version: String,
    val tagName: String,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val assets: List<ReleaseAsset>,
    /** True for releases flagged as pre-release by the forge or with a SemVer pre-release tag. */
    val prerelease: Boolean = false
)

sealed interface UpdateCheckResult {
    data class UpToDate(val currentVersion: String) : UpdateCheckResult
    data class UpdateAvailable(
        val currentVersion: String,
        val release: ReleaseInfo,
        val matchingAsset: ReleaseAsset?
    ) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

interface UpdateChecker {
    suspend fun checkForUpdate(
        currentVersion: String,
        platform: UpdatePlatform
    ): UpdateCheckResult
}

object ReleaseAssetMatcher {
    fun selectAsset(assets: List<ReleaseAsset>, platform: UpdatePlatform): ReleaseAsset? {
        val safeAssets = assets.filter { it.downloadUrl.startsWith("https://", ignoreCase = true) }
        return when (platform) {
            UpdatePlatform.LINUX_APPIMAGE ->
                safeAssets.firstOrNull { it.name.endsWith(".AppImage", ignoreCase = true) }
            UpdatePlatform.LINUX_FLATPAK ->
                safeAssets.firstOrNull { it.name.endsWith(".flatpak", ignoreCase = true) }
            UpdatePlatform.ANDROID_APK ->
                safeAssets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
        }
    }

    fun isNewer(currentVersion: String, candidateVersion: String): Boolean {
        val cur = SemVer.parse(currentVersion) ?: return false
        val cand = SemVer.parse(candidateVersion) ?: return false
        return cand > cur
    }
}
