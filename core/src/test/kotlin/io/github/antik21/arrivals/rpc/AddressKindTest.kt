package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.PAYER
import io.github.antik21.arrivals.USDC
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

private const val SYSTEM = "11111111111111111111111111111111"
private const val TOKEN = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
private const val TOKEN_2022 = "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb"
private const val CLOCK = "SysvarC1ock11111111111111111111111111111111"
private const val EMPTY = """["","base64"]"""

class AddressKindTest {
    private val node = FakeNode()
    private val client = node.client()

    private fun account(
        owner: String,
        data: String = EMPTY,
        executable: Boolean = false,
    ) = Json.parseToJsonElement("""{"owner":"$owner","executable":$executable,"data":$data}""").jsonObject

    private fun parsed(type: String) = """{"program":"spl-token","parsed":{"type":"$type","info":{}}}"""

    private suspend fun kindOf(
        address: Address,
        owner: String? = null,
        data: String = EMPTY,
        executable: Boolean = false,
    ): AddressKind {
        if (owner == null) node.accounts.remove(address) else node.accounts[address] = account(owner, data, executable)
        return client.addressKind(address)
    }

    @Test
    fun `knows programs and sysvars without asking the node`() =
        runTest {
            listOf(SYSTEM, TOKEN, TOKEN_2022, CLOCK, "MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr").forEach {
                assertEquals(AddressKind.Program, client.addressKind(Address(it)), it)
            }
            // Burns what it receives; no program, and nobody's wallet.
            assertEquals(AddressKind.Other, client.addressKind(Address("1nc1nerator11111111111111111111111111111111")))

            assertEquals(0, node.calls.size)
        }

    @Test
    fun `calls only an unused or plain address on the curve a wallet`() =
        runTest {
            assertEquals(AddressKind.Wallet, kindOf(PAYER))
            assertEquals(AddressKind.Wallet, kindOf(PAYER, SYSTEM))
            // A token account that does not exist yet looks exactly like this.
            assertEquals(AddressKind.Other, kindOf(MERCHANT_ATA))
            assertEquals(AddressKind.Other, kindOf(MERCHANT_ATA, SYSTEM))
        }

    @Test
    fun `an account too large to take is judged without its data`() =
        runTest {
            val wanted = listOf(Triple(SYSTEM, false, AddressKind.Other), Triple(TOKEN, true, AddressKind.Program))
            wanted.forEach { (owner, executable, kind) ->
                node.accounts[PAYER] = account(owner, """["","base64"]""", executable)
                node.intercept = { method, _ ->
                    if (method == "getAccountInfo" && "jsonParsed" in node.requests.last().toString()) {
                        throw RpcException.Malformed("$TOO_LARGE: by this node's measure")
                    }
                    null
                }

                assertEquals(kind, client.addressKind(PAYER))
            }
        }

    @Test
    fun `tells token accounts, mints and programs apart`() =
        runTest {
            for (program in listOf(TOKEN, TOKEN_2022)) {
                assertEquals(AddressKind.TokenAccount, kindOf(MERCHANT_ATA, program, parsed("account")))
                assertEquals(AddressKind.TokenAccount, kindOf(PAYER, program, parsed("account")))
                assertEquals(AddressKind.Mint, kindOf(USDC.mint, program, parsed("mint")))
                assertEquals(AddressKind.Other, kindOf(PAYER, program, parsed("multisig")))
                assertEquals(AddressKind.Other, kindOf(PAYER, program, """["AAAA","base64"]"""))
            }
            assertEquals(AddressKind.Program, kindOf(PAYER, TOKEN, executable = true))
            assertEquals(AddressKind.Other, kindOf(PAYER, SYSTEM, """["AAAA","base64"]"""))
            assertEquals(AddressKind.Other, kindOf(PAYER, SYSTEM, """{"program":"nonce","parsed":{}}"""))
            assertEquals(AddressKind.Other, kindOf(PAYER, USDC.mint.base58))
        }

    @Test
    fun `does not guess when the node cannot say`() =
        runTest {
            node.intercept = { method, _ -> RpcHttpResponse(503, "").takeIf { method == "getAccountInfo" } }
            assertFailsWith<RpcException.Unreachable> { client.addressKind(PAYER) }

            node.intercept = { _, _ -> null }
            node.genesis = node.genesis.reversed()
            assertFailsWith<RpcException.WrongCluster> { node.client().addressKind(PAYER) }
            assertFailsWith<RpcException.WrongCluster> { node.client().clusterTime() }
        }

    private fun clock(time: String) =
        account(
            "Sysvar1111111111111111111111111111111111111",
            """{"program":"sysvar","parsed":{"type":"clock","info":{"slot":5,"unixTimestamp":$time}}}""",
        )

    @Test
    fun `reads the chain's clock in one request`() =
        runTest {
            node.accounts[Address(CLOCK)] = clock("1798427938")

            assertEquals(Instant.ofEpochSecond(1798427938), client.clusterTime())
            node.calls.clear()
            client.clusterTime()

            assertEquals(listOf("getAccountInfo" to CLOCK), node.calls)
        }

    @Test
    fun `gives no time for a clock it cannot read`() =
        runTest {
            assertFailsWith<RpcException.Malformed> { client.clusterTime() }
            for (time in listOf("-1", "99999999999999", "\"soon\"")) {
                node.accounts[Address(CLOCK)] = clock(time)
                assertFailsWith<RpcException.Malformed>(time) { client.clusterTime() }
            }
            node.accounts[Address(CLOCK)] = account(SYSTEM)
            assertFailsWith<RpcException.Malformed> { client.clusterTime() }
        }

    @Test
    fun `without a node answers only what it can be sure of`() {
        assertEquals(AddressKind.Program, offlineAddressKind(Address(TOKEN)))
        assertEquals(AddressKind.Program, offlineAddressKind(Address(CLOCK)))
        assertEquals(AddressKind.Other, offlineAddressKind(Address("1nc1nerator11111111111111111111111111111111")))
        // On or off the curve, something may be there.
        listOf(PAYER, MERCHANT_ATA, USDC.mint).forEach { assertNull(offlineAddressKind(it), it.base58) }
    }
}
