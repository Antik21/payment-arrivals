package io.github.antik21.arrivals

import io.github.antik21.arrivals.rpc.OkHttpRpcTransport
import kotlin.test.Test
import kotlin.test.assertFailsWith

class ConfigurationTest {
    private val genesis = Cluster.DEVNET.genesisHash

    @Test
    fun `refuses an address that cannot be asked`() {
        listOf("", "   ", "node", "ftp://node.example", "https://", "http://exa mple.com", "ws://localhost:8900")
            .forEach {
                assertFailsWith<IllegalArgumentException>(it) { Cluster("x", it, genesis) }
                assertFailsWith<IllegalArgumentException>(it) { OkHttpRpcTransport(it) }
            }
    }

    @Test
    fun `plain http is for this computer only`() {
        listOf("http://node.example", "http://192.168.1.5:8899", "http://127.0.0.1.example.com", "http://10.0.2.3")
            .forEach {
                assertFailsWith<IllegalArgumentException>(it) { Cluster("x", it, genesis) }
                assertFailsWith<IllegalArgumentException>(it) { OkHttpRpcTransport(it) }
            }
        listOf("http://localhost:8899", "http://127.0.0.1", "http://[::1]:8899", "http://10.0.2.2:8899").forEach {
            Cluster("x", it, genesis)
            OkHttpRpcTransport(it)
        }
        Cluster("x", "https://node.example/key?api=1", genesis)
    }

    @Test
    fun `refuses a blank name and a genesis hash of another form`() {
        val url = Cluster.DEVNET.rpcUrl
        assertFailsWith<IllegalArgumentException> { Cluster(" ", url, genesis) }
        listOf("", "genesis", "0".repeat(44), genesis + "x", " $genesis").forEach {
            assertFailsWith<IllegalArgumentException>(it) { Cluster("x", url, it) }
        }
        assertFailsWith<IllegalArgumentException> { Cluster("devnet", "nonsense", Cluster.DEVNET.genesisHash) }
    }

    @Test
    fun `refuses token decimals an amount cannot have`() {
        val mint = Token.DEVNET_USDC.mint
        listOf(-1, 256).forEach { assertFailsWith<IllegalArgumentException> { Token(mint, it, "X") } }
        listOf(0, 255).forEach { Token(mint, it, "X") }
    }
}
