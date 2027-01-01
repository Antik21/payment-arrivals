package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.redactedUrl
import io.github.antik21.arrivals.requireEndpoint
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.IOException
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Starts the message of a [RpcException.Malformed] that asking for less would avoid. */
internal const val TOO_LARGE = "Answer too large"

/** Delivers one JSON-RPC request body to a node. */
public fun interface RpcTransport {
    /**
     * Returns whatever HTTP answer arrived, including error statuses. Must be main-safe and cancellable.
     *
     * The library sets no time or size limit on an implementation: it has to bound both itself. What it throws other
     * than [IOException] is a bug and reaches the caller of the library as it is.
     *
     * The message of an [IOException] is dropped, as it may name the URL with its key: the library keeps only types
     * and stack traces. An [RpcException] thrown here is passed on as it is, so put no URL or key into its text.
     *
     * @throws IOException when no answer arrived.
     */
    public suspend fun post(body: String): RpcHttpResponse
}

/**
 * [retryAfter] is the `Retry-After` header when it is a number of seconds; its HTTP-date form is ignored.
 * [body] may be empty for an error status.
 */
public class RpcHttpResponse(
    public val status: Int,
    public val body: String,
    public val retryAfter: Duration? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is RpcHttpResponse && status == other.status && body == other.body && retryAfter == other.retryAfter

    override fun hashCode(): Int = listOf(status, body, retryAfter).hashCode()

    // The body is the node's answer in full: long, and about the application's payments.
    override fun toString(): String =
        "RpcHttpResponse(status=$status, body=${body.length} chars, retryAfter=$retryAfter)"
}

/**
 * HTTP POST over OkHttp to [url] only, redirects refused. Timeouts and interceptors come from [client].
 *
 * Every call has a total timeout: that of [client], or 15 seconds when it has none, because one node that sends a
 * byte at a time would otherwise hold a scan for ever. Set your own `callTimeout` to wait longer.
 *
 * A request other than a `get…` method is posted once: OkHttp would otherwise repeat it after a 408, a 503 or a cut
 * connection, and the answer to the second post hides what the first did. It also gets a connection of its own, so
 * that one the server closed cannot fail it.
 *
 * An answer of more than 2 MiB, counted after decompression, is refused as [RpcException.Malformed]; the body of an
 * error status is not read. A [RuntimeException] of an interceptor is reported as [IOException], and an [Error] is
 * thrown to the caller: neither stays on a thread of OkHttp, where it would end an Android process.
 *
 * @throws IllegalArgumentException for a [url] that is not https, or http to this computer (see [Cluster]).
 *
 * [Cluster]: io.github.antik21.arrivals.Cluster
 */
public class OkHttpRpcTransport(
    url: String,
    client: OkHttpClient = OkHttpClient(),
) : RpcTransport {
    private val url = requireEndpoint(url)

    // A redirect would send requests to a host the application did not configure.
    private val client =
        client
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .apply {
                if (client.callTimeoutMillis == 0) callTimeout(CALL_TIMEOUT)
                // First, so that it sees what every other interceptor throws.
                interceptors().add(0, Interceptor(::reportingBugs))
                // Last, so that OkHttp's own retries never see a header it may fail to parse.
                addNetworkInterceptor(::withoutUnusedRetryAfter)
            }.build()

    // Sends never reuse a connection: one the server has closed would fail a request that may not be repeated.
    private val sending =
        this.client
            .newBuilder()
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            .build()

    override fun toString(): String = "OkHttpRpcTransport(url=${redactedUrl(url)})"

    override suspend fun post(body: String): RpcHttpResponse {
        // Only a read may be repeated: the answer to a second send hides what the first one did.
        val reads = "\"method\":\"get" in body
        val json = body.toRequestBody(JSON)
        val request =
            Request
                .Builder()
                .url(url)
                .post(if (reads) json else once(json))
                .build()
        val call = (if (reads) client else sending).newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(
                        call: Call,
                        e: IOException,
                    ) = continuation.resumeWithException(if (e is Carried) e.error else e)

                    // Whatever is thrown here must resume the caller, or it waits for ever.
                    override fun onResponse(
                        call: Call,
                        response: Response,
                    ) {
                        try {
                            continuation.resume(response.use(::read))
                        } catch (e: IOException) {
                            continuation.resumeWithException(e)
                        } catch (e: RuntimeException) {
                            continuation.resumeWithException(failedClient(e))
                        } catch (e: Throwable) {
                            continuation.resumeWithException(e)
                        }
                    }
                },
            )
        }
    }

    // OkHttp repeats a POST on its own after 408, 503 or a cut.
    private fun once(json: RequestBody): RequestBody =
        object : RequestBody() {
            override fun contentType() = json.contentType()

            override fun contentLength() = json.contentLength()

            override fun isOneShot() = true

            override fun writeTo(sink: BufferedSink) = json.writeTo(sink)
        }

    private fun read(response: Response): RpcHttpResponse {
        val retryAfter = response.header("Retry-After")?.toLongOrNull()?.let(Duration::ofSeconds)
        // A refusal says everything by its status, so its body is not worth reading.
        if (!response.isSuccessful) return RpcHttpResponse(response.code, "", retryAfter)
        val source = response.body.source()
        if (source.request(MAX_ANSWER_BYTES + 1)) {
            throw RpcException.Malformed("$TOO_LARGE: over $MAX_ANSWER_BYTES bytes")
        }
        // Always UTF-8, as JSON is: the charset a node claims is not to be trusted.
        return RpcHttpResponse(response.code, source.readUtf8().removePrefix("\uFEFF"), retryAfter)
    }

    private fun withoutUnusedRetryAfter(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.code == TOO_MANY_REQUESTS) return response
        return response.newBuilder().removeHeader("Retry-After").build()
    }

    private fun reportingBugs(chain: Interceptor.Chain): Response =
        try {
            chain.proceed(chain.request())
        } catch (e: RuntimeException) {
            throw failedClient(e)
        } catch (e: Error) {
            // Thrown on here it would end the thread of OkHttp; carried across, it reaches the caller.
            throw Carried(e)
        }

    private class Carried(
        val error: Error,
    ) : IOException(error)

    private fun failedClient(cause: RuntimeException) = IOException("The HTTP client failed", cause)

    private companion object {
        val JSON = "application/json".toMediaType()
        const val TOO_MANY_REQUESTS = 429
        val CALL_TIMEOUT: Duration = Duration.ofSeconds(15)

        // 1000 signatures with memos measured 0.27 MB; a longer page is asked for again in smaller ones.
        const val MAX_ANSWER_BYTES = 2L * 1024 * 1024
    }
}
