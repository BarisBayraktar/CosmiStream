package app.cosmistream.update

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Release authenticity: every release ships `SHA256SUMS` (sha256sum format, `<hex>  <basename>`)
 * and `SHA256SUMS.sig` (base64 of the raw 64-byte Ed25519 signature over the exact bytes of
 * SHA256SUMS). An update is installed only if the signature verifies with the embedded release
 * key and the downloaded file's SHA-256 matches its SHA256SUMS line.
 */
@OptIn(ExperimentalEncodingApi::class)
object UpdateSignature {
    const val SUMS_ASSET_NAME: String = "SHA256SUMS"
    const val SIG_ASSET_NAME: String = "SHA256SUMS.sig"

    /** CosmiStream release signing key (Ed25519, base64 X.509 SubjectPublicKeyInfo DER). */
    const val RELEASE_PUBLIC_KEY_B64: String = "MCowBQYDK2VwAyEAF+/pTC+j3UfRGR5ZEtEHfpyjvFBwRv+vnyp9eLb023U="

    /** Upper bounds for the two metadata files. */
    const val MAX_SUMS_BYTES: Long = 256L * 1024L
    const val MAX_SIG_BYTES: Long = 4L * 1024L

    private val SHA256_LINE = Regex("^([0-9a-fA-F]{64}) [ *](.+)$")

    fun loadPublicKey(base64Spki: String = RELEASE_PUBLIC_KEY_B64): PublicKey {
        val der = Base64.decode(base64Spki.trim())
        return KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(der))
    }

    /**
     * Verifies [signatureFile] (base64 text of a raw 64-byte Ed25519 signature) over the exact
     * bytes of [sumsFile]. Returns false for any malformed input; never throws for bad data.
     */
    fun verify(
        sumsFile: ByteArray,
        signatureFile: ByteArray,
        publicKey: PublicKey = loadPublicKey()
    ): Boolean = runCatching {
        val text = String(signatureFile, Charsets.US_ASCII).trim()
        if (text.isEmpty() || text.length > 256) return@runCatching false
        val sig = Base64.decode(text)
        if (sig.size != 64) return@runCatching false
        Signature.getInstance("Ed25519").run {
            initVerify(publicKey)
            update(sumsFile)
            verify(sig)
        }
    }.getOrDefault(false)

    /**
     * Like [verify] with the release key, but on every system: Android before 13 has no Ed25519 of its own.
     */
    fun verifyAnywhere(sumsFile: ByteArray, signatureFile: ByteArray): Boolean = runCatching {
        val text = String(signatureFile, Charsets.US_ASCII).trim()
        if (text.isEmpty() || text.length > 256) return@runCatching false
        // The raw key is the last 32 bytes of its X.509 form.
        val key = Base64.decode(RELEASE_PUBLIC_KEY_B64).let { it.copyOfRange(it.size - 32, it.size) }
        Ed25519.verify(key, sumsFile, Base64.decode(text))
    }.getOrDefault(false)

    /** The version a SHA256SUMS file was signed for (its line `# CosmiStream 0.7.3`, a comment to sha256sum), or null. */
    fun signedVersion(sumsFile: ByteArray): String? =
        Regex("^# CosmiStream v?(\\S+)\r?$", RegexOption.MULTILINE).find(String(sumsFile, Charsets.UTF_8))?.groupValues?.get(1)

    /**
     * Parses sha256sum output into basename -> lowercase hex. Lines naming the same file twice
     * with different hashes make the whole file invalid (returns null).
     */
    fun parseSums(sumsFile: ByteArray): Map<String, String>? {
        val out = LinkedHashMap<String, String>()
        for (rawLine in String(sumsFile, Charsets.UTF_8).split('\n')) {
            val line = rawLine.removeSuffix("\r")
            if (line.isBlank()) continue
            val m = SHA256_LINE.matchEntire(line) ?: continue
            val hash = m.groupValues[1].lowercase()
            val name = m.groupValues[2].trim().removePrefix("./")
            val base = name.substringAfterLast('/')
            if (base.isEmpty()) continue
            val prev = out.put(base, hash)
            if (prev != null && prev != hash) return null
        }
        return out
    }

    /**
     * Returns the expected SHA-256 of [assetName] (matched by basename) from a SHA256SUMS file
     * whose signature has been verified. Throws if the signature is invalid or the asset is absent.
     */
    fun expectedSha256(
        sumsFile: ByteArray,
        signatureFile: ByteArray,
        assetName: String,
        publicKey: PublicKey = loadPublicKey()
    ): String {
        check(verify(sumsFile, signatureFile, publicKey)) { "Update signature is invalid" }
        val sums = parseSums(sumsFile) ?: error("SHA256SUMS is malformed")
        val base = assetName.substringAfterLast('/')
        return sums[base] ?: error("$base is not listed in SHA256SUMS")
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** Constant-time comparison of two hex digests (case-insensitive). */
    fun hexEquals(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.trim().lowercase().toByteArray(), b.trim().lowercase().toByteArray())
}
