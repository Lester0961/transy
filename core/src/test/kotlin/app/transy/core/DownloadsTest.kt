package app.transy.core

import app.transy.core.DownloadException.Reason
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.zip.GZIPOutputStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val content = ByteArray(300_000) { (it % 251).toByte() }
    private val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(content) } }.toByteArray()
    private val ranges = mutableListOf<String?>()
    private lateinit var server: HttpServer

    /** How many bytes the server sends before it stops, to imitate a dropped connection. */
    private var cutAfter = Int.MAX_VALUE

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val body = if (exchange.requestURI.path.endsWith(".gz")) packed else content
            val range = exchange.requestHeaders.getFirst("Range")
            ranges += range
            val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
            exchange.sendResponseHeaders(if (range == null) 200 else 206, (body.size - from).toLong())
            runCatching {
                exchange.responseBody.write(body, from, minOf(body.size - from, cutAfter))
                exchange.close()
            }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    private fun file(name: String = "model.bin", body: ByteArray = content, path: String = name) = ModelFile(
        name, "http://127.0.0.1:${server.address.port}/$path", body.size.toLong(),
        MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) },
    )

    private fun downloader(free: Long = Long.MAX_VALUE): Downloader {
        val directory = File(folder.root, "models")
        return Downloader(directory) { free }
    }

    @Test
    fun resumesAnInterruptedDownload() {
        val downloader = downloader()
        cutAfter = content.size / 2
        val error = assertThrows(DownloadException::class.java) { downloader.fetch(file()) }
        assertEquals(Reason.NETWORK, error.reason)
        assertFalse(downloader.isInstalled(file()))

        cutAfter = Int.MAX_VALUE
        downloader.fetch(file())

        assertEquals("bytes=${content.size / 2}-", ranges.last())
        assertArrayEquals(content, downloader.target(file()).readBytes())
        assertFalse(downloader.partial(file()).exists())
    }

    @Test
    fun unpacksGzipDownloads() {
        val model = file(body = packed, path = "model.bin.gz")
        val downloader = downloader()
        downloader.fetch(model)
        assertArrayEquals(content, downloader.target(model).readBytes())
    }

    @Test
    fun rejectsAWrongHashAndKeepsNothing() {
        val downloader = downloader()
        val model = file().copy(sha256 = "0".repeat(64))
        val error = assertThrows(DownloadException::class.java) { downloader.fetch(model) }
        assertEquals(Reason.CORRUPT, error.reason)
        assertFalse(downloader.isInstalled(model))
        assertFalse(downloader.partial(model).exists())
    }

    @Test
    fun refusesWhenThereIsNoSpace() {
        val error = assertThrows(DownloadException::class.java) { downloader(free = 1000).fetch(file()) }
        assertEquals(Reason.NO_SPACE, error.reason)
        assertTrue(ranges.isEmpty())
    }

    @Test
    fun cancelKeepsThePartForLater() {
        val downloader = downloader()
        var cancel = false
        assertThrows(CancellationException::class.java) {
            downloader.fetch(file(), cancelled = { cancel }) { cancel = true }
        }
        assertFalse(downloader.isInstalled(file()))
        assertTrue(downloader.partial(file()).length() > 0)
    }

    @Test
    fun doesNotRemoveAPackageInUse() {
        val leases = Leases()
        var removed = 0
        val first = leases.acquire("ko")
        val second = leases.acquire("ko")
        first.close()
        first.close()
        assertFalse(leases.removeIfUnused("ko") { removed++ })
        second.close()
        assertTrue(leases.removeIfUnused("ko") { removed++ })
        assertEquals(1, removed)
    }
}
