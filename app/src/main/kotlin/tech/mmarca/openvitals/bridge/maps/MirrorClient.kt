package tech.mmarca.openvitals.bridge.maps

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI

/** An answer of the mirror: its status, the headers this client reads, and the body to stream. */
class MirrorResponse(
    val status: Int,
    val headers: Map<String, String>,
    val body: InputStream,
    private val onClose: () -> Unit = {},
) : AutoCloseable {
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    override fun close() {
        runCatching { body.close() }
        onClose()
    }
}

/** The seam tests replace. Blocking: call it from a background thread. */
fun interface MirrorTransport {
    /** @throws IOException when the network fails; any HTTP status, error ones included, is a response. */
    fun get(url: String, headers: Map<String, String>): MirrorResponse
}

/** `HttpURLConnection` over HTTPS, following no redirect, so a file never comes from elsewhere. */
class UrlConnectionMirrorTransport(private val userAgent: String) : MirrorTransport {
    override fun get(url: String, headers: Map<String, String>): MirrorResponse {
        if (!url.startsWith("https://")) throw IOException("refusing a non-HTTPS request")
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("User-Agent", userAgent)
        headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
        val status = connection.responseCode
        val read = buildMap {
            listOf("Content-Length", "Content-Range", "ETag", "Last-Modified").forEach { name ->
                connection.getHeaderField(name)?.let { put(name, it) }
            }
        }
        val body = (if (status >= 400) connection.errorStream else connection.inputStream) ?: ByteArrayInputStream(ByteArray(0))
        return MirrorResponse(status, read, body) { connection.disconnect() }
    }
}

/** What a download came to. */
sealed interface DownloadResult {
    data class Done(val bytes: Long) : DownloadResult

    /** The mirror has no such file: for an elevation tile, a cell of open sea. */
    data object NotFound : DownloadResult

    data object Stopped : DownloadResult
}

/**
 * Reads the mirror: its listings, the start of a map, and files. A file goes to `<target>.part`
 * first and is renamed when whole, so a `.map` that exists is complete. A dropped download picks
 * up where it stopped: the next one asks for the rest of the same version (`If-Range` with the
 * ETag kept beside the part), and starts over when the mirror has a newer file.
 */
class MirrorClient(private val transport: MirrorTransport) {

    fun listing(folder: String): List<MirrorEntry> =
        transport.get(MapsforgeMirror.mapsUrl(folder), emptyMap()).use { response ->
            if (response.status != 200) throw IOException("the mirror answered ${response.status}")
            val bytes = response.body.readUpTo(MaxListingBytes + 1)
            if (bytes.size > MaxListingBytes) throw IOException("the listing is too large")
            MapsforgeMirror.parseListing(String(bytes, Charsets.UTF_8), folder)
        }

    /** The map's area, its exact size and the day it was made, from its first bytes. */
    fun mapInfo(path: String): MapInfo =
        transport.get(MapsforgeMirror.mapsUrl(path), mapOf("Range" to "bytes=0-${MapsforgeHeader.HeaderBytes - 1}")).use { response ->
            if (response.status != 206 && response.status != 200) throw IOException("the mirror answered ${response.status}")
            val bytes = response.body.readUpTo(MapsforgeHeader.HeaderBytes)
            val total = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                ?: response.header("Content-Length")?.toLongOrNull()?.takeIf { response.status == 200 }
            MapInfo(sizeBytes = total, box = MapsforgeHeader.boundingBox(bytes), createdMillis = MapsforgeHeader.createdMillis(bytes))
        }

    fun download(
        url: String,
        target: File,
        isStopped: () -> Boolean = { false },
        onProgress: (bytes: Long, total: Long?) -> Unit = { _, _ -> },
    ): DownloadResult {
        val part = File(target.path + ".part")
        val tag = File(target.path + ".etag")
        val have = if (part.isFile && tag.isFile) part.length() else 0L
        val headers = if (have > 0) mapOf("Range" to "bytes=$have-", "If-Range" to tag.readText()) else emptyMap()
        transport.get(url, headers).use { response ->
            val append = when (response.status) {
                206 -> response.header("Content-Range")?.startsWith("bytes $have-") == true
                200 -> false
                404 -> return DownloadResult.NotFound
                // The part is already whole: start again rather than guess.
                416 -> {
                    part.delete()
                    tag.delete()
                    throw IOException("the mirror refused the range")
                }
                else -> throw IOException("the mirror answered ${response.status}")
            }
            if (response.status == 206 && !append) throw IOException("the mirror sent another part than asked")
            val start = if (append) have else 0L
            val total = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                ?: response.header("Content-Length")?.toLongOrNull()?.plus(start)
            target.parentFile?.mkdirs()
            val etag = response.header("ETag")
            if (etag != null) tag.writeText(etag) else tag.delete()
            var written = start
            FileOutputStream(part, append).use { output ->
                val buffer = ByteArray(BufferBytes)
                var lastReport = 0L
                while (true) {
                    if (isStopped()) return DownloadResult.Stopped
                    val read = response.body.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    written += read
                    if (written - lastReport >= ReportEveryBytes) {
                        onProgress(written, total)
                        lastReport = written
                    }
                }
            }
            if (total != null && written != total) throw IOException("the download ended early")
            onProgress(written, total)
            if (!part.renameTo(target)) throw IOException("could not keep the download")
            tag.delete()
            return DownloadResult.Done(written)
        }
    }

    /** At most [limit] bytes; InputStream.readNBytes needs API 33. */
    private fun InputStream.readUpTo(limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (output.size() < limit) {
            val read = read(buffer, 0, minOf(buffer.size, limit - output.size()))
            if (read < 0) break
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private companion object {
        const val MaxListingBytes = 2 shl 20
        const val BufferBytes = 64 * 1024
        const val ReportEveryBytes = 512L * 1024
    }
}

/** What [MirrorClient.mapInfo] learnt: [box] and [createdMillis] are null when the file is not a Mapsforge map. */
data class MapInfo(val sizeBytes: Long?, val box: BoundingBox?, val createdMillis: Long? = null)
