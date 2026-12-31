package app.transy.core

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.zip.GZIPInputStream

/** [size] and [sha256] describe the download; a `.gz` download is stored unpacked as [name]. */
data class ModelFile(val name: String, val url: String, val size: Long, val sha256: String)

class DownloadException(val reason: Reason, message: String, cause: Throwable? = null) : IOException(message, cause) {
    enum class Reason { NETWORK, CORRUPT, NO_SPACE }
}

/**
 * Downloads into [directory]. A file appears under its final name only after its size and hash were checked,
 * so anything present there is safe to load. Interrupted downloads resume from the `.part` file.
 */
class Downloader(private val directory: File, private val freeSpace: () -> Long = { directory.usableSpace }) {
    fun target(file: ModelFile) = File(directory, file.name)

    fun isInstalled(file: ModelFile) = target(file).isFile

    fun partial(file: ModelFile) = File(directory, "${file.name}.part")

    fun delete(file: ModelFile) {
        target(file).delete()
        partial(file).delete()
    }

    fun fetch(file: ModelFile, cancelled: () -> Boolean = { false }, progress: (Long) -> Unit = {}) {
        if (isInstalled(file)) return
        directory.mkdirs()
        val part = partial(file)
        if (part.length() > file.size) part.delete()
        val packed = file.url.endsWith(".gz")
        // Unpacked models are a little larger than their gzip; leave room for both plus a margin.
        val needed = file.size - part.length() + (if (packed) file.size * 2 else 0) + MARGIN
        if (freeSpace() < needed) throw DownloadException(DownloadException.Reason.NO_SPACE, "Not enough free space")
        try {
            if (part.length() < file.size) transfer(file, part, cancelled, progress)
            if (part.length() < file.size) {
                throw DownloadException(DownloadException.Reason.NETWORK, "Download stopped early")
            }
            if (sha256(part) != file.sha256) {
                part.delete()
                throw DownloadException(DownloadException.Reason.CORRUPT, "Checksum mismatch for ${file.name}")
            }
            install(part, target(file), packed)
        } catch (e: DownloadException) {
            throw e
        } catch (e: IOException) {
            val reason = if (freeSpace() < MARGIN) DownloadException.Reason.NO_SPACE else DownloadException.Reason.NETWORK
            throw DownloadException(reason, e.message ?: "Download failed", e)
        }
    }

    private fun transfer(file: ModelFile, part: File, cancelled: () -> Boolean, progress: (Long) -> Unit) {
        val connection = URI(file.url).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 30_000
        connection.readTimeout = 30_000
        var done = part.length()
        if (done > 0) connection.setRequestProperty("Range", "bytes=$done-")
        try {
            val resumed = when (connection.responseCode) {
                HttpURLConnection.HTTP_PARTIAL -> true
                HttpURLConnection.HTTP_OK -> false
                else -> throw IOException("Server answered ${connection.responseCode}")
            }
            if (!resumed) done = 0
            connection.inputStream.use { input ->
                java.io.FileOutputStream(part, resumed).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelled()) throw CancellationException("Download cancelled")
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        progress(done)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun install(part: File, target: File, packed: Boolean) {
        var ready = part
        if (packed) {
            ready = File(directory, "${target.name}.tmp")
            GZIPInputStream(part.inputStream()).use { input -> ready.outputStream().use(input::copyTo) }
        }
        Files.move(ready.toPath(), target.toPath(), StandardCopyOption.ATOMIC
