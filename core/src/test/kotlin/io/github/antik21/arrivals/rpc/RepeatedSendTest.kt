package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Cluster
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** What OkHttp would do on its own: repeat a request, or let a failure end one of its threads. */
class RepeatedSendTest {
    private val server = MockWebServer()
    private val signed = byteArrayOf(1) + ByteArray(64) { 7 } + byteArrayOf(1, 2, 3)

    @BeforeTest
    fun start() = server.start()

    @AfterTest
    fun stop() = server.close()

    private fun url() = server.url("/").toString()

    private fun reply(body: String) = server.enqueue(MockResponse.Builder().body(body).build())

    private fun client() = RpcClient(Cluster("test", url(), Cluster.DEVNET.genesisHash))

    private fun genesis() = reply("""{"jsonrpc":"2.0","id":1,"result":"${Cluster.DEVNET.genesisHash}"}""")

    @Test
    fun `a sent transaction is never posted again by itself`() {
        val failures =
            listOf(
                MockResponse
                    .Builder()
                    .code(503)
                    .addHeader("Retry-After", "0")
                    .build(),
                MockResponse.Builder().code(408).build(),
                MockResponse.Builder().onResponseStart(SocketEffect.ShutdownConnection).build(),
            )
        failures.forEach { failure ->
            val client = client()
            genesis()
            server.enqueue(failure)
            reply("""{"jsonrpc":"2.0","id":1,"error":{"code":-32002,"message":"Blockhash not found"}}""")
            runBlocking { client.verifyCluster() }
            val before = server.requestCount

            // Unreachable is "may have been sent"; a refusal from a second post would not be.
            assertFailsWith<RpcException.Unreachable> {
                runBlocking { withTimeout(20_000) { client.sendTransaction(signed) } }
            }

            assertEquals(1, server.requestCount - before, "$failure")
            // Takes the refusal no second request came for.
            runBlocking { runCatching { OkHttpRpcTransport(url()).post("{}") } }
        }
    }

    @Test
    fun `a pooled connection the server has closed fails neither a read nor a send`() {
        fun closing(body: String) =
            server.enqueue(
                MockResponse
                    .Builder()
                    .body(body)
                    .onResponseEnd(SocketEffect.ShutdownConnection)
                    .build(),
            )
        val read = """{"method":"getSlot"}"""
        val send = """{"method":"sendTransaction"}"""
        closing("1")
        closing("2")
        reply("3")
        val transport = OkHttpRpcTransport(url())

        val answers =
            listOf(read, read, send).map { body ->
                runBlocking { transport.post(body).body }.also { Thread.sleep(200) }
            }

        assertEquals(listOf("1", "2", "3"), answers)
    }

    @Test
    fun `no retry header of a failure makes the client fail by itself`() {
        listOf(503 to "99999999999", 503 to "86400", 429 to "99999999999").forEach { (code, header) ->
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(code)
                    .addHeader("Retry-After", header)
                    .build(),
            )
            val before = server.requestCount

            val answer = runBlocking { OkHttpRpcTransport(url()).post("""{"method":"getSlot"}""") }

            assertEquals(code, answer.status, "$code $header")
            assertEquals(1, server.requestCount - before, "$code $header")
        }
    }

    @Test
    fun `an error of an interceptor reaches the caller`() {
        val escaped = mutableListOf<Throwable>()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> synchronized(escaped) { escaped += e } }
        try {
            val http = OkHttpClient.Builder().addInterceptor(Interceptor { throw NoClassDefFoundError("x") }).build()

            assertFailsWith<NoClassDefFoundError> { runBlocking { OkHttpRpcTransport(url(), http).post("{}") } }

            Thread.sleep(200)
            assertEquals(emptyList(), synchronized(escaped) { escaped.toList() })
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
    }
}
