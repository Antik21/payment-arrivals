package io.github.antik21.arrivals.rpc

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Delivers one JSON-RPC request body to a node. */
public fun interface RpcTransport {
    /**
     * Returns whatever HTTP answer arrived, including error statuses.
     * Must be main-safe and cancellable.
     *
     * @throws IOException when no answer arrived.
     */
    public suspend fun post(body: String): RpcHttpResponse
}

/** [retryAfterSeconds] is the `Retry-After` header when it is a number of seconds. */
public class RpcHttpResponse(
    public val status: Int,
    public val body: String,
    public val retryAfterSeconds: Long? = null,
)

/** HTTP POST over OkHttp to [url] only, redirects refused. Timeouts and interceptors come from [client]. */
public class OkHttpRpcTransport(
    private val url: String,
    client: OkHttpClient = OkHttpClient(),
) : RpcTransport {
    // A redirect would send requests to a host the application did not configure.
    private val client =
        client
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

    override suspend fun post(body: String): RpcHttpResponse {
        val request =
            Request
                .Builder()
                .url(url)
                .post(body.toRequestBody(JSON))
                .build()
        val call = client.newCall(request)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(
                        call: Call,
                        e: IOException,
                    ) = continuation.resumeWithException(e)

                    override fun onResponse(
                        call: Call,
                        response: Response,
                    ) {
                        try {
                            val answer =
                                response.use {
                                    RpcHttpResponse(it.code, it.body.string(), it.header("Retry-After")?.toLongOrNull())
                                }
                            continuation.resume(answer)
                        } catch (e: IOException) {
                            continuation.resumeWithException(e)
                        }
                    }
                },
            )
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}
