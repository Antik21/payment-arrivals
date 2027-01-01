package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MERCHANT
import io.github.antik21.arrivals.Row
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.Listing
import io.github.antik21.arrivals.detect.detectTransfers
import io.github.antik21.arrivals.rateLimited
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.GzipSink
import okio.Source
import okio.Timeout
import okio.buffer
import java.net.ServerSocket
import java.time.Duration
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val MIB = 1024 * 1024

/** What a broken or hostile node can put on the wire. */
class HostileAnswerTest {
    private val server = MockWebServer()
    private val genesis = Cluster.DEVNET.genesisHash

    @BeforeTest
    fun start() = server.start()

    @AfterTest
    fun stop() = server.close()

    private fun client(http: OkHttpClient = OkHttpClient()) =
        RpcClient(local(), OkHttpRpcTransport(server.url("/").toString(), http))

    private fun local() = Cluster("test", server.url("/").toString(), genesis)

    private fun answer(result: String) = """{"jsonrpc":"2.0","id":1,"result":$result}"""

    private fun reply(
        body: String,
        code: Int = 200,
        header: Pair<String, String>? = null,
    ) {
        val response = MockResponse.Builder().code(code).body(body)
        header?.let { response.addHeader(it.first, it.second) }
        server.enqueue(response.build())
    }

    private fun genesisAnswer(client: RpcClient) = runBlocking { withTimeout(30_000) { client.verifyCluster() } }

    private fun retryAfter(client: RpcClient) =
        assertFailsWith<RpcException.RateLimited> { genesisAnswer(client) }.retryAfter

    @Test
    fun `a Retry-After too large is cut to the cap, whoever hands it over`() {
        val cap = Duration.ofMinutes(2)
        listOf(86_400L, Long.MAX_VALUE).forEach { seconds ->
            assertEquals(
                cap,
                retryAfter(RpcClient(local(), { RpcHttpResponse(429, "", Duration.ofSeconds(seconds)) })),
                "$seconds",
            )
        }
        assertEquals(cap, RpcException.RateLimited(Duration.ofSeconds(Long.MAX_VALUE)).retryAfter)
        reply("", 429, "Retry-After" to "86400")
        assertEquals(cap, retryAfter(client()))
    }

    @Test
    fun `a Retry-After that is negative or not a number of seconds says nothing`() {
        assertNull(retryAfter(RpcClient(local(), { rateLimited(-5) })))
        listOf("-1", "Wed, 21 Oct 2015 07:28:00 GMT", "99999999999999999999", "soon").forEach {
            reply("", 429, "Retry-After" to it)
            assertNull(retryAfter(client()), it)
        }
    }

    @Test
    fun `an answer over the limit is refused, whatever its length header says`() {
        reply(answer("\"" + "x".repeat(3 * MIB) + "\""))

        assertFailsWith<RpcException.Malformed> { genesisAnswer(client()) }
    }

    @Test
    fun `the limit counts bytes after decompression`() {
        val packed = Buffer()
        GzipSink(packed).buffer().use { sink ->
            sink.writeUtf8("""{"jsonrpc":"2.0","id":1,"result":"$genesis","pad":"""")
            repeat(64) { sink.writeUtf8("x".repeat(MIB)) }
            sink.writeUtf8("\"}")
        }
        assertTrue(packed.size < MIB)
        server.enqueue(
            MockResponse
                .Builder()
                .body(packed)
                .addHeader("Content-Encoding", "gzip")
                .build(),
        )

        assertFailsWith<RpcException.Malformed> { genesisAnswer(client()) }
    }

    @Test
    fun `a large honest answer is read`() {
        reply("""{"jsonrpc":"2.0","id":1,"result":"$genesis","pad":"${"x".repeat(3 * MIB / 2)}"}""")

        genesisAnswer(client())
    }

    @Test
    fun `nesting no node needs is refused before it is parsed`() {
        listOf("[" to "]", "{\"a\":" to "}").forEach { (open, close) ->
            reply(answer(open.repeat(100_000) + "1" + close.repeat(100_000)))

            assertFailsWith<RpcException.Malformed> { genesisAnswer(client()) }
        }
        // Brackets inside a string nest nothing.
        reply("""{"jsonrpc":"2.0","id":1,"result":"$genesis","memo":"\"${"[{".repeat(500)}"}""")
        genesisAnswer(client())
    }

    @Test
    fun `a charset the answer claims changes nothing`() {
        listOf("application/json; charset=klingon", "text/html; charset=UTF-32").forEach {
            reply(answer("\"$genesis\""), header = "Content-Type" to it)

            genesisAnswer(client())
        }
    }

    @Test
    fun `a signature of another length is not stored`() {
        reply(answer("\"$genesis\""))
        reply(answer("""[{"signature":"${"5".repeat(89)}","slot":1,"err":null}]"""))
        val client = client()

        assertFailsWith<RpcException.Malformed> {
            runBlocking { client.signatures(Address("11111111111111111111111111111111"), null, 1) }
        }
    }

    @Test
    fun `text of the node is cut in errors`() {
        val huge = "m".repeat(100_000)
        reply("""{"jsonrpc":"2.0","id":1,"error":{"code":-32000,"message":"$huge","data":{"err":"$huge"}}}""")
        val error = assertFailsWith<RpcException.NodeError> { genesisAnswer(client()) }
        assertTrue(error.message.orEmpty().length < 2_000)
        assertNull(error.transactionError)

        reply(answer("\"$huge\""))
        val wrong = assertFailsWith<RpcException.WrongCluster> { genesisAnswer(client()) }
        assertTrue(wrong.message.orEmpty().length < 200 && wrong.genesisHash.length < 100)
    }

    /** Sends a header and then a byte at a time, so that no single read ever times out. */
    private fun dripping(test: (url: String) -> Unit) {
        ServerSocket(0).use { listener ->
            val serving =
                thread(isDaemon = true) {
                    runCatching {
                        listener.accept().use { socket ->
                            val out = socket.getOutputStream()
                            out.write("HTTP/1.1 200 OK\r\nContent-Length: 100000\r\n\r\n".toByteArray())
                            while (true) {
                                out.write(' '.code)
                                out.flush()
                                Thread.sleep(200)
                            }
                        }
                    }
                }
            test("http://127.0.0.1:${listener.localPort}")
            serving.interrupt()
        }
    }

    @Test
    fun `a node that drips bytes cannot hold a call, with the default client`() =
        dripping { url ->
            assertFailsWith<RpcException.Unreachable> {
                runBlocking { withTimeout(40_000) { RpcClient(Cluster("test", url, genesis)).verifyCluster() } }
            }
        }

    @Test
    fun `a client passed with no call timeout gets the default one`() =
        dripping { url ->
            val http = OkHttpClient.Builder().callTimeout(Duration.ZERO).build()
            val client = RpcClient(Cluster("test", url, genesis), OkHttpRpcTransport(url, http))

            assertFailsWith<RpcException.Unreachable> {
                runBlocking { withTimeout(40_000) { client.verifyCluster() } }
            }
        }

    private fun intercepting(interceptor: Interceptor) =
        client(OkHttpClient.Builder().addInterceptor(interceptor).build())

    /** Runs [test] and returns what escaped on other threads, which is what kills an Android process. */
    private fun uncaught(test: () -> Unit): List<Throwable> {
        val escaped = mutableListOf<Throwable>()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> synchronized(escaped) { escaped += e } }
        try {
            test()
            Thread.sleep(200)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
        return escaped
    }

    @Test
    fun `an interceptor that throws is reported and crashes no thread`() {
        val client = intercepting { error("broken interceptor") }

        val escaped =
            uncaught {
                val failure = assertFailsWith<RpcException.Unreachable> { genesisAnswer(client) }
                // Where it broke, not what it said: a foreign message may hold the node's key.
                assertContains(failure.cause?.stackTraceToString().orEmpty(), "IllegalStateException")
            }

        assertEquals(emptyList(), escaped)
    }

    @Test
    fun `a body that throws anything resumes the call`() {
        val broken =
            object : Source {
                override fun read(
                    sink: Buffer,
                    byteCount: Long,
                ): Long = error("broken body")

                override fun timeout() = Timeout.NONE

                override fun close() = Unit
            }
        val client =
            intercepting { chain ->
                val response = chain.proceed(chain.request())
                val body = broken.buffer().asResponseBody("application/json".toMediaType())
                response.newBuilder().body(body).build()
            }
        reply(answer("\"$genesis\""))

        val escaped = uncaught { assertFailsWith<RpcException.Unreachable> { genesisAnswer(client) } }

        assertEquals(emptyList(), escaped)
    }

    @Test
    fun `an answer of very many elements is refused before it is parsed`() {
        val body = answer("[" + "{},".repeat(2_700_000) + "{}]")

        assertFailsWith<RpcException.Malformed> { parseJson(body) }
    }

    @Test
    fun `a transaction naming more accounts than one can hold is refused`() {
        val rows = (0 until 4000).map { Row(numbered(it, 1), MERCHANT, "0", "1", numbered(it, 2)) }
        val json = FakeTransaction("big", rows).json()
        val listing = Listing("big", 0, Confirmation.Finalized, MERCHANT)

        assertFailsWith<RpcException.Malformed> {
            runBlocking { withTimeout(10_000) { detectTransfers(json, listing, setOf(MERCHANT)) } }
        }
    }

    private fun numbered(
        index: Int,
        kind: Int,
    ) = Address.of(
        ByteArray(32).also {
            it[0] = (index shr 8).toByte()
            it[1] = index.toByte()
            it[2] = kind.toByte()
        },
    )

    @Test
    fun `a block height far above the chain's is refused`() {
        val client = client()
        reply(answer("\"$genesis\""))
        genesisAnswer(client)
        reply(answer("""{"value":{"blockhash":"b","lastValidBlockHeight":9223372036854775807}}"""))
        reply(answer("1000"))

        assertFailsWith<RpcException.Malformed> { runBlocking { client.latestBlockhash() } }
    }
}
