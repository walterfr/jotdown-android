package br.com.jotdown.data.sync.onedrive

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URLEncoder
import java.time.Instant
import java.util.concurrent.TimeUnit

/** One entry of a OneDrive file's version history. */
data class OneDriveVersion(
    val id: String,
    /** Epoch millis, or null when Graph sent no parseable date. */
    val lastModified: Long?,
    val size: Long
)

/** The requested file does not exist in the app folder. */
class OneDriveNotFoundException(message: String = "No backup found on OneDrive") : IOException(message)

/** Inclusive byte range of one upload chunk. */
data class ChunkRange(val start: Long, val endInclusive: Long) {
    val length: Long get() = endInclusive - start + 1
    fun contentRange(total: Long): String = "bytes $start-$endInclusive/$total"
}

/**
 * Minimal Microsoft Graph client for the app folder (`/me/drive/special/approot`).
 * Built on OkHttp 3 + Gson; [tokenSupplier] returns a valid access token and
 * [onUnauthorized] invalidates it so the next supplier call refreshes.
 */
class OneDriveGraphClient(
    private val tokenSupplier: suspend () -> String,
    private val onUnauthorized: suspend () -> Unit = {},
    baseUrl: String = DEFAULT_BASE_URL,
    private val client: OkHttpClient = defaultClient,
    private val gson: Gson = Gson()
) {
    private val baseUrl = baseUrl.trimEnd('/')

    suspend fun me(): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            execute(authenticated = true) { Request.Builder().url("$baseUrl/me").get() }.use { resp ->
                if (!resp.isSuccessful) throw httpError(resp)
                val dto = gson.fromJson(resp.body()?.string(), MeDto::class.java)
                dto?.userPrincipalName?.takeIf { it.isNotBlank() } ?: dto?.mail?.takeIf { it.isNotBlank() }
            }
        }
    }

    suspend fun uploadAppFolderFile(name: String, file: File): Result<Unit> = withContext(Dispatchers.IO) {
        val total = file.length()
        if (!file.isFile || total <= 0L) {
            return@withContext Result.failure(IOException("Backup file is empty or missing"))
        }

        val uploadUrl = try {
            val body = RequestBody.create(JSON, CREATE_SESSION_BODY)
            execute(authenticated = true) {
                Request.Builder().url("${itemUrl(name)}/createUploadSession").post(body)
            }.use { resp ->
                if (!resp.isSuccessful) throw httpError(resp)
                gson.fromJson(resp.body()?.string(), UploadSessionDto::class.java)?.uploadUrl
                    ?: throw IOException("Upload session without uploadUrl")
            }
        } catch (e: Exception) {
            return@withContext Result.failure(e)
        }

        try {
            RandomAccessFile(file, "r").use { raf ->
                var start = 0L
                while (true) {
                    val range = nextChunk(start, total)
                    // The upload URL is pre-authenticated: never send the bearer token to it.
                    val done = execute(authenticated = false) {
                        Request.Builder()
                            .url(uploadUrl)
                            .header("Content-Range", range.contentRange(total))
                            .put(FileRangeBody(raf, range))
                    }.use { resp ->
                        when (resp.code()) {
                            200, 201 -> true
                            202 -> {
                                val progress = gson.fromJson(resp.body()?.string(), UploadProgressDto::class.java)
                                start = parseNextStart(progress?.nextExpectedRanges) ?: (range.endInclusive + 1)
                                if (start >= total) throw IOException("Upload session expects bytes past end of file")
                                false
                            }
                            else -> throw httpError(resp)
                        }
                    }
                    if (done) break
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            runCatching {
                client.newCall(Request.Builder().url(uploadUrl).delete().build()).execute().close()
            }
            Result.failure(e)
        }
    }

    suspend fun downloadAppFolderFile(name: String, dest: File): Result<Unit> =
        download("${itemUrl(name)}/content", dest)

    suspend fun listVersions(name: String): Result<List<OneDriveVersion>> = withContext(Dispatchers.IO) {
        runCatching {
            execute(authenticated = true) { Request.Builder().url("${itemUrl(name)}/versions").get() }.use { resp ->
                if (resp.code() == 404) throw OneDriveNotFoundException()
                if (!resp.isSuccessful) throw httpError(resp)
                val dto = gson.fromJson(resp.body()?.string(), VersionListDto::class.java)
                dto?.value.orEmpty().mapNotNull { v ->
                    val id = v.id ?: return@mapNotNull null
                    OneDriveVersion(
                        id = id,
                        lastModified = v.lastModifiedDateTime?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
                        size = v.size ?: 0L
                    )
                }
            }
        }
    }

    suspend fun downloadVersion(name: String, versionId: String, dest: File): Result<Unit> =
        download("${itemUrl(name)}/versions/${encodePathSegment(versionId)}/content", dest)

    private suspend fun download(url: String, dest: File): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            // Graph answers with a 302 to a pre-authenticated URL on another host;
            // OkHttp drops the Authorization header when following it.
            execute(authenticated = true) { Request.Builder().url(url).get() }.use { resp ->
                if (resp.code() == 404) throw OneDriveNotFoundException()
                if (!resp.isSuccessful) throw httpError(resp)
                val body = resp.body() ?: throw IOException("Empty response body")
                body.byteStream().use { input ->
                    FileOutputStream(dest).use { output -> input.copyTo(output) }
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            runCatching { dest.delete() }
            Result.failure(e)
        }
    }

    /**
     * Runs a request with the retry policy: 429/503 wait for Retry-After (up to
     * [MAX_ATTEMPTS] tries) and a 401 refreshes the token once.
     */
    private suspend fun execute(authenticated: Boolean, build: () -> Request.Builder): Response {
        var attempt = 1
        var refreshed = false
        while (true) {
            val builder = build()
            if (authenticated) builder.header("Authorization", "Bearer ${tokenSupplier()}")
            val resp = client.newCall(builder.build()).execute()
            val code = resp.code()
            if (code == 401 && authenticated && !refreshed) {
                resp.close()
                refreshed = true
                onUnauthorized()
                continue
            }
            if ((code == 429 || code == 503) && attempt < MAX_ATTEMPTS) {
                val waitSeconds = parseRetryAfter(resp.header("Retry-After")) ?: (1L shl attempt)
                resp.close()
                delay(waitSeconds.coerceIn(0L, MAX_RETRY_AFTER_SECONDS) * 1000L)
                attempt++
                continue
            }
            return resp
        }
    }

    private fun itemUrl(name: String): String =
        "$baseUrl/me/drive/special/approot:/${encodePathSegment(name)}:"

    private fun httpError(resp: Response): IOException = IOException("HTTP ${resp.code()}")

    /** Streams [range] of the file without loading the whole chunk in memory. */
    private class FileRangeBody(private val raf: RandomAccessFile, private val range: ChunkRange) : RequestBody() {
        override fun contentType(): MediaType? = OCTET_STREAM
        override fun contentLength(): Long = range.length
        override fun writeTo(sink: BufferedSink) {
            val buffer = ByteArray(64 * 1024)
            var remaining = range.length
            raf.seek(range.start)
            while (remaining > 0) {
                val read = raf.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read < 0) throw IOException("Unexpected end of file")
                sink.write(buffer, 0, read)
                remaining -= read
            }
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://graph.microsoft.com/v1.0"
        /** Graph requires chunks in multiples of 320 KiB; 10 MiB = 32 × 320 KiB. */
        const val CHUNK_UNIT = 327_680L
        const val CHUNK_SIZE = 32 * CHUNK_UNIT
        const val MAX_ATTEMPTS = 3
        private const val MAX_RETRY_AFTER_SECONDS = 60L

        internal const val CREATE_SESSION_BODY =
            """{"item":{"@microsoft.graph.conflictBehavior":"replace"}}"""

        private val JSON = MediaType.parse("application/json; charset=utf-8")
        private val OCTET_STREAM = MediaType.parse("application/octet-stream")

        private val defaultClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .writeTimeout(60, TimeUnit.SECONDS)
                .build()
        }

        /** The chunk starting at [start], at most [chunkSize] bytes, clamped to [total]. */
        fun nextChunk(start: Long, total: Long, chunkSize: Long = CHUNK_SIZE): ChunkRange {
            require(total > 0 && start in 0 until total) { "Invalid chunk start $start for size $total" }
            return ChunkRange(start, minOf(start + chunkSize, total) - 1)
        }

        /** Every chunk of a sequential upload of [total] bytes. */
        fun chunkRanges(total: Long, chunkSize: Long = CHUNK_SIZE): List<ChunkRange> {
            val ranges = mutableListOf<ChunkRange>()
            var start = 0L
            while (start < total) {
                val range = nextChunk(start, total, chunkSize)
                ranges += range
                start = range.endInclusive + 1
            }
            return ranges
        }

        /** First offset of Graph's `nextExpectedRanges` (e.g. `"26-"` or `"26-100"`). */
        fun parseNextStart(nextExpectedRanges: List<String>?): Long? =
            nextExpectedRanges?.firstOrNull()?.substringBefore('-')?.trim()?.toLongOrNull()

        fun parseRetryAfter(value: String?): Long? = value?.trim()?.toLongOrNull()?.takeIf { it >= 0 }

        /** Percent-encodes one path segment (spaces as %20, ':' and '/' escaped). */
        fun encodePathSegment(segment: String): String =
            URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
    }
}

internal class MeDto(
    @SerializedName("userPrincipalName") val userPrincipalName: String? = null,
    @SerializedName("mail") val mail: String? = null
)

internal class UploadSessionDto(
    @SerializedName("uploadUrl") val uploadUrl: String? = null
)

internal class UploadProgressDto(
    @SerializedName("nextExpectedRanges") val nextExpectedRanges: List<String>? = null
)

internal class VersionListDto(
    @SerializedName("value") val value: List<VersionDto>? = null
)

internal class VersionDto(
    @SerializedName("id") val id: String? = null,
    @SerializedName("lastModifiedDateTime") val lastModifiedDateTime: String? = null,
    @SerializedName("size") val size: Long? = null
)
