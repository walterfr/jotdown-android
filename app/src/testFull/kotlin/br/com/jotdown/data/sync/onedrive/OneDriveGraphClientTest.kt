package br.com.jotdown.data.sync.onedrive

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

class OneDriveGraphClientTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer
    private var tokenCalls = 0
    private var unauthorizedCalls = 0

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        tokenCalls = 0
        unauthorizedCalls = 0
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun client() = OneDriveGraphClient(
        tokenSupplier = { tokenCalls++; "token-$tokenCalls" },
        onUnauthorized = { unauthorizedCalls++ },
        baseUrl = server.url("/v1.0").toString()
    )

    private fun fileOfSize(size: Long): File {
        val file = tmp.newFile("backup.zip")
        file.outputStream().use { out ->
            val block = ByteArray(1024 * 1024) { 7 }
            var remaining = size
            while (remaining > 0) {
                val n = minOf(block.size.toLong(), remaining).toInt()
                out.write(block, 0, n)
                remaining -= n
            }
        }
        return file
    }

    @Test
    fun chunkSize_isMultipleOf320KiB() {
        assertEquals(10L * 1024 * 1024, OneDriveGraphClient.CHUNK_SIZE)
        assertEquals(0L, OneDriveGraphClient.CHUNK_SIZE % 327_680L)
    }

    @Test
    fun chunkRanges_splits25MiBIntoThreeChunks() {
        val total = 25L * 1024 * 1024
        val ranges = OneDriveGraphClient.chunkRanges(total)
        assertEquals(3, ranges.size)
        assertEquals("bytes 0-10485759/26214400", ranges[0].contentRange(total))
        assertEquals("bytes 10485760-20971519/26214400", ranges[1].contentRange(total))
        assertEquals("bytes 20971520-26214399/26214400", ranges[2].contentRange(total))
        assertEquals(total, ranges.sumOf { it.length })
    }

    @Test
    fun chunkRanges_smallAndExactSizes() {
        assertEquals(listOf(ChunkRange(0, 99)), OneDriveGraphClient.chunkRanges(100))
        val exact = OneDriveGraphClient.chunkRanges(2 * OneDriveGraphClient.CHUNK_SIZE)
        assertEquals(2, exact.size)
        assertEquals(2 * OneDriveGraphClient.CHUNK_SIZE - 1, exact[1].endInclusive)
        assertTrue(OneDriveGraphClient.chunkRanges(0).isEmpty())
    }

    @Test
    fun parseHelpers() {
        assertEquals(26L, OneDriveGraphClient.parseNextStart(listOf("26-")))
        assertEquals(26L, OneDriveGraphClient.parseNextStart(listOf("26-100", "200-")))
        assertNull(OneDriveGraphClient.parseNextStart(emptyList()))
        assertNull(OneDriveGraphClient.parseNextStart(null))
        assertEquals(0L, OneDriveGraphClient.parseRetryAfter("0"))
        assertEquals(5L, OneDriveGraphClient.parseRetryAfter(" 5 "))
        assertNull(OneDriveGraphClient.parseRetryAfter("Wed, 21 Oct 2026 07:28:00 GMT"))
        assertEquals("my%20backup%3A1.zip", OneDriveGraphClient.encodePathSegment("my backup:1.zip"))
    }

    @Test
    fun upload_usesSessionChunksWithoutAuthorization() = runBlocking<Unit> {
        val total = 25L * 1024 * 1024
        val file = fileOfSize(total)
        val uploadUrl = server.url("/upload/session-1").toString()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"uploadUrl":"$uploadUrl"}"""))
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{"nextExpectedRanges":["10485760-"]}"""))
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{"nextExpectedRanges":["20971520-"]}"""))
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"id":"item"}"""))

        val result = client().uploadAppFolderFile("jotdown_backup.zip", file)
        assertTrue(result.exceptionOrNull()?.toString() ?: "", result.isSuccess)

        val create = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("POST", create.method)
        assertEquals("/v1.0/me/drive/special/approot:/jotdown_backup.zip:/createUploadSession", create.path)
        assertEquals("Bearer token-1", create.getHeader("Authorization"))
        assertEquals(
            """{"item":{"@microsoft.graph.conflictBehavior":"replace"}}""",
            create.body.readUtf8()
        )

        val expected = listOf(
            "bytes 0-10485759/26214400" to 10485760L,
            "bytes 10485760-20971519/26214400" to 10485760L,
            "bytes 20971520-26214399/26214400" to 5242880L
        )
        expected.forEach { (range, length) ->
            val put = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("PUT", put.method)
            assertEquals("/upload/session-1", put.path)
            assertEquals(range, put.getHeader("Content-Range"))
            assertNull(put.getHeader("Authorization"))
            assertEquals(length, put.bodySize)
        }
        assertEquals(4, server.requestCount)
    }

    @Test
    fun upload_followsNextExpectedRanges() = runBlocking<Unit> {
        val total = 15L * 1024 * 1024
        val file = fileOfSize(total)
        val uploadUrl = server.url("/upload/s").toString()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"uploadUrl":"$uploadUrl"}"""))
        // Server only kept the first 5 MiB: the client must resend from there.
        server.enqueue(MockResponse().setResponseCode(202).setBody("""{"nextExpectedRanges":["5242880-"]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        assertTrue(client().uploadAppFolderFile("jotdown_backup.zip", file).isSuccess)
        server.takeRequest()
        assertEquals("bytes 0-10485759/15728640", server.takeRequest().getHeader("Content-Range"))
        assertEquals("bytes 5242880-15728639/15728640", server.takeRequest().getHeader("Content-Range"))
    }

    @Test
    fun upload_failureDeletesSession() = runBlocking<Unit> {
        val file = fileOfSize(1000)
        val uploadUrl = server.url("/upload/s").toString()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"uploadUrl":"$uploadUrl"}"""))
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setResponseCode(204))

        assertTrue(client().uploadAppFolderFile("jotdown_backup.zip", file).isFailure)
        server.takeRequest()
        assertEquals("PUT", server.takeRequest().method)
        val delete = server.takeRequest(5, TimeUnit.SECONDS)!!
        assertEquals("DELETE", delete.method)
        assertEquals("/upload/s", delete.path)
        assertNull(delete.getHeader("Authorization"))
    }

    @Test
    fun retriesOn429WithRetryAfter() = runBlocking<Unit> {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "0"))
        server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"userPrincipalName":"user@example.com"}"""))

        val result = client().me()
        assertEquals("user@example.com", result.getOrNull())
        assertEquals(3, server.requestCount)
    }

    @Test
    fun givesUpAfterThreeAttempts() = runBlocking<Unit> {
        repeat(3) { server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "0")) }
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

        assertTrue(client().me().isFailure)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun refreshesTokenOnceOn401() = runBlocking<Unit> {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"mail":"m@example.com"}"""))

        assertEquals("m@example.com", client().me().getOrNull())
        assertEquals(1, unauthorizedCalls)
        assertEquals("Bearer token-1", server.takeRequest().getHeader("Authorization"))
        assertEquals("Bearer token-2", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun download404_failsWithNotFound() = runBlocking<Unit> {
        server.enqueue(MockResponse().setResponseCode(404))
        val dest = File(tmp.root, "out.zip")

        val result = client().downloadAppFolderFile("jotdown_backup.zip", dest)
        assertTrue(result.exceptionOrNull() is OneDriveNotFoundException)
        assertTrue(!dest.exists())
        assertEquals(
            "/v1.0/me/drive/special/approot:/jotdown_backup.zip:/content",
            server.takeRequest().path
        )
    }

    @Test
    fun download_writesBody() = runBlocking<Unit> {
        server.enqueue(MockResponse().setResponseCode(200).setBody("PK-content"))
        val dest = File(tmp.root, "out.zip")

        assertTrue(client().downloadAppFolderFile("jotdown_backup.zip", dest).isSuccess)
        assertEquals("PK-content", dest.readText())
    }

    @Test
    fun listVersions_parsesFields() = runBlocking<Unit> {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"value":[{"id":"2.0","lastModifiedDateTime":"2026-11-30T10:00:00Z","size":2048},
                   {"id":"1.0","lastModifiedDateTime":"2026-11-29T10:00:00.123Z","size":1024}]}"""
            )
        )

        val versions = client().listVersions("jotdown_backup.zip").getOrThrow()
        assertEquals(2, versions.size)
        assertEquals(OneDriveVersion("2.0", 1796032800000L, 2048), versions[0])
        assertEquals("1.0", versions[1].id)
        assertEquals("/v1.0/me/drive/special/approot:/jotdown_backup.zip:/versions", server.takeRequest().path)
    }
}
