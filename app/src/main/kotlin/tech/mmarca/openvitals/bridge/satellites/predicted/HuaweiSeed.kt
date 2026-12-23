package tech.mmarca.openvitals.bridge.satellites.predicted

import java.net.URI
import java.security.MessageDigest

/**
 * Huawei's HiEE.dat, the seed of the predicted orbits: where Huawei's configuration server says
 * it is, the check that it came whole, and the week it covers. The server answers a plain
 * request, without an account, with one entry: the file's address on Huawei's download servers,
 * its version, and a SHA-256 of the file followed by that version.
 */
object HuaweiSeed {
    /** The configuration entry Huawei Health asks for the predicted orbits a watch takes as HW_EE. */
    const val CONFIG_URL = "https://configserver-dre.platform.hicloud.com/servicesupport/updateserver/data/com.huawei.higeo_dataModule_PGNSSConfig?type=HW_EE"

    /** HiEE.dat is about 460 KB; a file far bigger is not one. */
    const val MAX_BYTES = 4 * 1024 * 1024

    /** The only host the file is taken from: Huawei's download servers. */
    private const val DOWNLOAD_HOST_SUFFIX = ".dbankcdn.com"

    class Source(val url: String, val version: String, val signature: String)

    /** The file's address, version and signature, from the server's answer; throws where the answer is not one entry for it. */
    fun source(answer: String): Source {
        val url = field(answer, "downloadUrl")
        val version = field(answer, "ver")
        val signature = field(answer, "signature").lowercase()
        require(Regex("\"downloadUrl\"").findAll(answer).count() == 1) { "Huawei's answer lists more than one file" }
        val uri = URI(url)
        require(uri.scheme == "https" && uri.host?.endsWith(DOWNLOAD_HOST_SUFFIX) == true) { "Huawei's answer points outside its download servers" }
        require(version.isNotEmpty() && version.all(Char::isDigit)) { "Huawei's answer has no version" }
        require(Regex("[0-9a-f]{64}").matches(signature)) { "Huawei's answer has no signature" }
        return Source(url, version, signature)
    }

    private fun field(answer: String, name: String): String =
        Regex("\"$name\"\\s*:\\s*\"([^\"]*)\"").find(answer)?.groupValues?.get(1)?.replace("\\/", "/")
            ?: throw IllegalArgumentException("Huawei's answer has no $name")

    /** Whether [bytes] are the file [source] names: its SHA-256, followed by the version, is the signature. */
    fun whole(bytes: ByteArray, source: Source): Boolean {
        val digest = MessageDigest.getInstance("SHA-256").apply {
            update(bytes)
            update(source.version.toByteArray(Charsets.US_ASCII))
        }.digest()
        return digest.joinToString("") { "%02x".format(it) } == source.signature
    }

    /** The GPS seconds the seed covers, from its seedInfo; null where it has none. */
    fun window(bytes: ByteArray): LongRange? {
        val info = decodeSeedField(seedText(bytes), "\"seedInfo\":\"") ?: return null
        if (info.size < 9) return null
        fun be32(at: Int) = (0 until 4).fold(0L) { v, i -> (v shl 8) or (info[at + i].toLong() and 0xFF) }
        val start = be32(0)
        val end = be32(4)
        return if (start in 1 until end) start..end else null
    }

    /** Whether a seed covering [window] can make the three days of files from the two-hour slot holding [gpsNow]. */
    fun covers(window: LongRange, gpsNow: Long): Boolean {
        val slot = gpsNow / SLOT_SECONDS * SLOT_SECONDS
        return window.first <= slot && window.last >= slot + PredictedOrbits.DAYS * SECONDS_PER_DAY + 2 * SLOT_SECONDS
    }
}
