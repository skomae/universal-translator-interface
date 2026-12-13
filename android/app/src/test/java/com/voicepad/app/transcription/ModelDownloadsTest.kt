package com.voicepad.app.transcription

import com.voicepad.app.speech.LocalVoice
import com.voicepad.models.BlindLoad
import com.voicepad.models.ModelFetcher
import com.voicepad.models.ModelSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.random.Random

/** What the app adds to the shared downloader: staging, cleaning up, pins, and what reaches the model folder. */
class ModelDownloadsTest {
    private lateinit var dir: File
    private lateinit var server: ServerSocket
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var body = ByteArray(0)
    /** How much of [body] the server sends before it hangs up. */
    private var sent = Int.MAX_VALUE

    private val staging get() = File(dir, "downloads")
    private val target get() = File(dir, "model")
    private val source get() = ModelSource("http://127.0.0.1:${server.localPort}/model.tar.bz2", body.size.toLong())

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("downloads").toFile()
        server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (true) runCatching { server.accept().use(::answer) }.onFailure { if (server.isClosed) return@thread }
        }
    }

    @After
    fun tearDown() {
        server.close()
        scope.cancel()
        dir.deleteRecursively()
    }

    private fun answer(socket: Socket) {
        val request = socket.getInputStream().bufferedReader()
        val from = generateSequence { request.readLine()?.ifEmpty { null } }.toList()
            .firstOrNull { it.startsWith("Range:") }?.filter(Char::isDigit)?.toInt() ?: 0
        val out = socket.getOutputStream()
        val status = if (from > 0) "206 Partial Content\r\nContent-Range: bytes $from-${body.size - 1}/${body.size}" else "200 OK"
        out.write("HTTP/1.1 $status\r\nContent-Length: ${body.size - from}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(body, from, minOf(body.size, maxOf(sent, from)) - from)
        out.flush()
    }

    private fun downloads() = ModelDownloads(staging, ModelFetcher(scope, attempts = 1), BlindLoad(scope))

    private fun install() = runBlocking {
        downloads().fetchAndUnpack(source, "Model", {}) { input ->
            target.deleteRecursively()
            target.mkdirs()
            TarBz2.unpack(input, target) { true }
        }
    }

    private fun archive(content: ByteArray): ByteArray {
        val bytes = ByteArrayOutputStream()
        TarArchiveOutputStream(BZip2CompressorOutputStream(bytes)).use { tar ->
            tar.putArchiveEntry(TarArchiveEntry("top/model.int8.onnx").apply { size = content.size.toLong() })
            tar.write(content)
            tar.closeArchiveEntry()
        }
        return bytes.toByteArray()
    }

    @Test
    fun `a stopped download is kept and finished later, leaving nothing behind`() {
        val content = Random(1).nextBytes(300_000)
        body = archive(content)
        sent = 100_000
        assertNotNull(runCatching { install() }.exceptionOrNull())
        assertEquals(100_000L, File(staging, "model.tar.bz2.part").length())

        sent = Int.MAX_VALUE
        install()
        assertTrue(content.contentEquals(File(target, "model.int8.onnx").readBytes()))
        assertEquals(emptyList<String>(), staging.list().orEmpty().toList())
    }

    @Test
    fun `an archive that can't be unpacked isn't kept`() {
        body = Random(2).nextBytes(300_000)
        assertNotNull(runCatching { install() }.exceptionOrNull())
        assertEquals(emptyList<String>(), staging.list().orEmpty().toList())
    }

    @Test
    fun `discard deletes what had arrived`() {
        body = archive(Random(3).nextBytes(300_000))
        sent = 100_000
        runCatching { install() }
        downloads().discard(source)
        assertEquals(emptyList<String>(), staging.list().orEmpty().toList())
    }

    @Test
    fun `every download has a size, and a hash that looks like one`() {
        val engines = EngineChoice.entries.filter { it.kind != EngineChoice.Kind.AUTO }.map { it.source }
        for (source in engines + LocalVoice.entries.map { it.source } + LocalVoice.ENGLISH_LEXICON) {
            assertTrue(source.url, (source.bytes ?: 0) > 0)
            source.sha256?.let { assertTrue(source.url, Regex("[0-9a-f]{64}").matches(it)) }
        }
    }

    @Test
    fun `the README gives the hashes the app checks`() {
        for (hash in listOf(EngineChoice.SENSE_VOICE.sha256, EngineChoice.PARAKEET_V3.sha256, LocalVoice.KITTEN_EN.sha256)) {
            assertTrue(ModelReadme.TEXT.contains("sha256 $hash"))
        }
    }

    @Test
    fun `half files and notes stay out of the model folder`() {
        for (suffix in listOf(".part", ".part.from", ".checked", ".unchecked")) {
            assertFalse(suffix, ModelFolder.belongsToModel("campplus_zh_en.onnx$suffix"))
        }
        assertTrue(ModelFolder.belongsToModel("campplus_zh_en.onnx"))
        assertTrue(ModelFolder.belongsToModel("tokens.txt"))
    }
}
