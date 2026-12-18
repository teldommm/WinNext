package steam.client

import android.content.Context
import storage.FileUtils
import android.util.Log
import java.io.File
import java.security.cert.CertificateFactory

object CaBundleExtractor {
    private const val OUT_NAME = "winlitesteam_cacert.pem"

    /** Rebuild from the current system trust store, publishing only a completely validated bundle. */
    @Synchronized
    fun ensureBundle(context: Context): String {
        val out = File(context.filesDir, OUT_NAME)
        val previous = runCatching { out.readBytes().takeIf(::validBundle) }.getOrNull()
        try {
            // Android 14+ can update the system trust store independently through Conscrypt.
            val apex = File("/apex/com.android.conscrypt/cacerts")
            val source = if (apex.isDirectory) apex else File("/system/etc/security/cacerts")
            val files = checkNotNull(source.listFiles()) { "Cannot read system CA store" }
                .filter { it.isFile && it.name.matches(Regex("[0-9a-fA-F]{8}\\.[0-9]+")) }
                .sortedBy { it.name }
            check(files.isNotEmpty()) { "System CA store is empty" }
            val factory = CertificateFactory.getInstance("X.509")
            val bundle = buildString {
                for (file in files) {
                    // Parse each root rather than skipping unreadable/invalid certificates.
                    val cert = file.inputStream().use { factory.generateCertificate(it) }
                    val base64 = java.util.Base64.getMimeEncoder(64, byteArrayOf(10)).encodeToString(cert.encoded)
                    append("-----BEGIN CERTIFICATE-----\n").append(base64).append("\n-----END CERTIFICATE-----\n")
                }
            }.toByteArray(Charsets.US_ASCII)
            check(validBundle(bundle)) { "Invalid system CA bundle" }
            if (previous == null || !previous.contentEquals(bundle)) {
                check(FileUtils.write(out, bundle)) { "Cannot publish CA bundle" }
            }
            return out.absolutePath
        } catch (e: Exception) {
            Log.w("CaBundleExtractor", "WinLiteSteam CA bundle update failed", e)
            return if (previous != null) out.absolutePath else ""
        }
    }

    private fun validBundle(bytes: ByteArray): Boolean = runCatching {
        val text = bytes.toString(Charsets.US_ASCII)
        val pem = Regex("-----BEGIN CERTIFICATE-----\\s+[A-Za-z0-9+/=\\r\\n]+-----END CERTIFICATE-----")
        val matches = pem.findAll(text).toList()
        matches.isNotEmpty() && pem.replace(text, "").isBlank() &&
            CertificateFactory.getInstance("X.509").generateCertificates(bytes.inputStream()).size == matches.size
    }.getOrDefault(false)
}
