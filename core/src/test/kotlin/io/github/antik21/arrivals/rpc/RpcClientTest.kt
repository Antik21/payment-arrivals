package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.MERCHANT
import io.github.antik21.arrivals.USDC
import io.github.antik21.arrivals.resource
import io.github.antik21.arrivals.sig
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RpcClientTest {
    private val server = MockWebServer()

    // Its node has already proved the cluster, so that each test enqueues only what it is about.
    private lateinit var verified: RpcClient

    @BeforeTest
    fun start() {
        server.start()
        result("\"${Cluster.DEVNET.genesisHash}\"")
        verified = client()
        runBlocking { verified.verifyCluster() }
        server.takeRequest()
    }

    @AfterTest
    fun stop() = server.close()

    private fun client() = RpcClient(Cluster("test", server.url("/").toString(), Cluster.DEVNET.genesisHash))

    private fun reply(
        body: String,
        code: Int = 200,
        retryAfter: String? = null,
    ) {
        val response = MockResponse.Builder().code(code).body(body)
        retryAfter?.let { response.addHeader("Retry-After", it) }
        server.enqueue(response.build())
    }

    private fun result(json: String) = reply("""{"jsonrpc":"2.0","id":1,"result":$json}""")

    private fun signatures() = runBlocking { verified.signatures(MERCHANT, null, 10) }

    @Test
    fun `reads a devnet signature listing`() {
        reply(resource("signatures.json"))
        result("537695241")

        val listed = signatures()

        assertEquals(5, listed.size)
        assertEquals(537695241L, listed.first().slot)
        assertEquals(11, listed.first().transactionIndex)
        assertEquals(true, listed.first().finalized)
        assertEquals(listOf(false, false, false, false, true), listed.map { it.failed })
        assertEquals("POST", server.takeRequest().method)
    }

    @Test
    fun `429 carries Retry-After`() {
        reply("slow down", code = 429, retryAfter = "7")

        val error = assertFailsWith<RpcException.RateLimited> { signatures() }

        assertEquals(Duration.ofSeconds(7), error.retryAfter)
    }

    @Test
    fun `429 inside a JSON-RPC error is a rate limit too`() {
        reply("""{"jsonrpc":"2.0","id":1,"error":{"code":429,"message":"Too many requests"}}""")

        assertFailsWith<RpcException.RateLimited> { signatures() }
    }

    @Test
    fun `HTTP and node errors are reported as such`() {
        reply("", code = 503)
        assertFailsWith<RpcException.Unreachable> { signatures() }
        reply("""{"jsonrpc":"2.0","id":1,"error":{"code":-32005,"message":"unhealthy"}}""")
        assertEquals(-32005L, assertFailsWith<RpcException.NodeError> { signatures() }.code)
    }

    @Test
    fun `a redirect is not followed`() {
        server.enqueue(
            MockResponse
                .Builder()
                .code(307)
                .addHeader("Location", "/elsewhere")
                .build(),
        )

        assertFailsWith<RpcException.Unreachable> { signatures() }

        assertEquals(2, server.requestCount)
    }

    @Test
    fun `asks for transactions up to version 1`() {
        result("""{"slot":7}""")

        runBlocking { verified.transaction("sig", 7) { } }

        val body = server.takeRequest().body!!.utf8()
        assertTrue("\"maxSupportedTransactionVersion\":1" in body, body)
        assertTrue("\"minContextSlot\":7" in body, body)
    }

    @Test
    fun `a newer transaction version is a failure of its own`() {
        reply("""{"jsonrpc":"2.0","id":1,"error":{"code":-32015,"message":"Transaction version (2) unsupported"}}""")

        assertFailsWith<RpcException.UnsupportedTransactionVersion> {
            runBlocking { verified.transaction("sig", 0) { } }
        }
    }

    @Test
    fun `malformed answers never read as an empty history`() {
        listOf(
            "<html>",
            "{\"jsonrpc\"",
            "[]",
            "{}",
            """{"result":null}""",
            """{"result":{}}""",
            """{"result":[{}]}""",
            """{"result":[{"signature":"${sig("a")}","slot":1}]}""",
            """{"result":[{"signature":"${sig("a")}","slot":"1","err":null}]}""",
        ).forEach {
            reply(it)
            assertFailsWith<RpcException.Malformed>(it) { signatures() }
        }
    }

    @Test
    fun `a dropped connection is unreachable`() {
        val client = client()
        server.close()

        assertFailsWith<RpcException.Unreachable> { runBlocking { client.verifyCluster() } }
    }

    @Test
    fun `refuses another cluster`() {
        result("\"mainnet-like\"")

        val error = assertFailsWith<RpcException.WrongCluster> { runBlocking { client().verifyCluster() } }

        assertEquals("mainnet-like", error.genesisHash)
    }

    @Test
    fun `loads the devnet USDC mint`() {
        reply(resource("usdc-mint.json"))

        assertEquals(USDC, runBlocking { verified.loadToken(USDC.mint, "USDC") })
    }

    @Test
    fun `says why there is no usable mint`() {
        fun account(
            owner: String,
            type: String = "mint",
        ) = """{"value":{"owner":"$owner","data":{"parsed":{"type":"$type","info":{"decimals":6}}}}}"""
        val token = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
        listOf(
            """{"value":null}""" to MintException.Reason.NoAccount,
            account("TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb") to MintException.Reason.Token2022,
            account("11111111111111111111111111111111") to MintException.Reason.NotTokenProgram,
            account(token, "account") to MintException.Reason.NotAMint,
        ).forEach { (answer, reason) ->
            result(answer)

            val error = assertFailsWith<MintException> { runBlocking { verified.loadToken(USDC.mint, "X") } }

            assertEquals(reason, error.reason)
        }
    }

    @Test
    fun `decimals outside u8 are malformed, not truncated`() {
        val owner = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
        for (decimals in listOf("-1", "256", "4294967302")) {
            result(
                """{"value":{"owner":"$owner","data":{"parsed":{"type":"mint","info":{"decimals":$decimals}}}}}""",
            )

            assertFailsWith<RpcException.Malformed>(decimals) { runBlocking { verified.loadToken(USDC.mint, "X") } }
        }
    }
}
