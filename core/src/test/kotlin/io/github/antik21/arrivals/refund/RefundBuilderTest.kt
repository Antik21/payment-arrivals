package io.github.antik21.arrivals.refund

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.MERCHANT
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.OTHER_MINT
import io.github.antik21.arrivals.PAYER
import io.github.antik21.arrivals.PAYER_ATA
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.USDC
import io.github.antik21.arrivals.copy
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.reference
import io.github.antik21.arrivals.refund.RefundException.Reason
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import io.github.antik21.arrivals.sig
import io.github.antik21.arrivals.usdc
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal val ORDER = order()
internal val PAYMENT =
    ObservedTransfer(
        signature = sig("a"),
        recipient = MERCHANT,
        asset = Asset.SplToken(USDC.mint, associated = true),
        amount = usdc("10"),
        accountKeys = setOf(ORDER.reference),
        payer = PAYER,
        slot = 1,
        position = 0,
        blockTime = START,
        confirmation = Confirmation.Finalized,
        foundVia = setOf(ORDER.reference),
    )

class RefundBuilderTest {
    private val node = FakeNode()
    private val builder = RefundBuilder(node.client())

    private suspend fun build(
        transfer: ObservedTransfer = PAYMENT,
        amount: String = "2.5",
        refunded: String = "0",
        destination: Address? = null,
    ) = builder.build(ORDER, transfer, usdc(amount), AlreadyRefunded(usdc(refunded)), destination)

    @Test
    fun `builds an unsigned create, transfer and memo for the payer`() =
        runTest {
            val refund = build()
            val wire = WireTransaction(refund.transaction)

            assertEquals(PAYER, refund.destinationOwner)
            assertEquals(true, refund.createsTokenAccount)
            assertEquals(FakeNode.LAST_VALID_HEIGHT, refund.lastValidBlockHeight)
            assertEquals(listOf(true), wire.signatures.map { signature -> signature.all { it == 0.toByte() } })
            assertEquals(MERCHANT, wire.accounts.first())
            assertEquals(Address(FakeNode.BLOCKHASH), wire.blockhash)

            val (create, transfer, memo) = wire.instructions
            assertEquals(Address("ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL"), create.program)
            assertEquals(listOf<Byte>(1), create.data)
            assertEquals(
                listOf(MERCHANT, PAYER_ATA, PAYER, USDC.mint, SYSTEM, TOKEN),
                create.accounts,
            )
            // TransferChecked is instruction 12, then a little-endian u64 amount and the decimals.
            assertEquals(TOKEN, transfer.program)
            assertEquals(listOf(MERCHANT_ATA, USDC.mint, PAYER_ATA, MERCHANT), transfer.accounts)
            assertEquals(listOf<Byte>(12, -96, 37, 38, 0, 0, 0, 0, 0, 6), transfer.data)
            assertEquals("refund:order-1:${PAYMENT.signature}", memo.data.toByteArray().decodeToString())
        }

    @Test
    fun `skips creation when the payer's token account exists`() =
        runTest {
            node.accounts[PAYER_ATA] = buildJsonObject {}

            val refund = build()

            assertEquals(false, refund.createsTokenAccount)
            assertEquals(2, WireTransaction(refund.transaction).instructions.size)
        }

    @Test
    fun `allows exactly what is left and nothing more`() =
        runTest {
            build(amount = "4", refunded = "6")

            listOf("4.000001" to "6", "10.000001" to "0", "1" to "10", "1" to "11").forEach {
                assertReason(Reason.MoreThanLeft) { build(amount = it.first, refunded = it.second) }
            }
        }

    @Test
    fun `a zero amount or foreign decimals are a mistake of the caller`() =
        runTest {
            assertFailsWith<IllegalArgumentException> { build(amount = "0") }
            listOf(TokenAmount(1u, 9) to usdc("0"), usdc("1") to TokenAmount(0u, 9)).forEach { (amount, before) ->
                assertFailsWith<IllegalArgumentException> {
                    builder.build(ORDER, PAYMENT, amount, AlreadyRefunded(before))
                }
            }
            assertEquals(0, node.calls.size)
        }

    @Test
    fun `says why by a reason, not only in words`() =
        runTest {
            assertReason(Reason.PayerUnknown) { build(PAYMENT.copy(payer = null)) }
            assertReason(Reason.SenderItself) { build(destination = MERCHANT) }
            assertReason(Reason.TokenMint) { build(destination = USDC.mint) }
            assertReason(Reason.OrderReference) { build(destination = ORDER.reference) }
            assertReason(Reason.KnownProgram) { build(destination = SYSTEM) }
            assertReason(Reason.OffCurve) { build(destination = PAYER_ATA) }
            val wallet = reference(90)
            listOf(
                account(TOKEN.base58) to Reason.TokenAccount,
                account(OTHER_MINT.base58) to Reason.ProgramAccount,
                account(SYSTEM.base58, data = """["AAAA","base64"]""") to Reason.AccountWithData,
            ).forEach { (state, reason) ->
                node.accounts[wallet] = state
                assertReason(reason) { build(destination = wallet) }
            }
        }

    private suspend fun assertReason(
        reason: Reason,
        block: suspend () -> Unit,
    ) = assertEquals(reason, assertFailsWith<RefundException> { block() }.reason)

    @Test
    fun `asks for an address when the payer is unknown or not a wallet`() =
        runTest {
            listOf(null, MERCHANT, PAYER_ATA).forEach {
                assertFailsWith<RefundException.AddressRequired> { build(PAYMENT.copy(payer = it)) }
            }
            assertFailsWith<RefundException.AddressRequired> { build(destination = PAYER_ATA) }
            val given = build(PAYMENT.copy(payer = null), destination = PAYER)
            assertEquals(PAYER, given.destinationOwner)
        }

    @Test
    fun `does not trust the payer of a transfer without the order's reference`() =
        runTest {
            val stray = PAYMENT.copy(accountKeys = setOf(MERCHANT))

            assertFailsWith<RefundException.AddressRequired> { build(stray) }
            assertEquals(PAYER, build(stray, destination = PAYER).destinationOwner)
        }

    @Test
    fun `builds nothing against another cluster`() =
        runTest {
            node.genesis = "other"

            assertFailsWith<RpcException.WrongCluster> { build() }
            assertEquals(0, node.count("getLatestBlockhash"))
        }

    @Test
    fun `refuses transfers that did not pay in the order's token`() =
        runTest {
            listOf(
                PAYMENT.copy(asset = Asset.Sol),
                PAYMENT.copy(asset = Asset.SplToken(USDC.mint, associated = false)),
                PAYMENT.copy(recipient = PAYER),
            ).zip(listOf(Reason.OtherAsset, Reason.OtherAsset, Reason.OtherRecipient))
                .forEach { (transfer, reason) -> assertReason(reason) { build(transfer) } }
        }

    @Test
    fun `refuses a transfer that can still vanish`() =
        runTest {
            assertReason(Reason.NotFinalized) { build(PAYMENT.copy(confirmation = Confirmation.Confirmed)) }
        }

    private companion object {
        val SYSTEM = Address("11111111111111111111111111111111")
        val TOKEN = Address("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA")
    }

    private fun account(
        owner: String,
        executable: Boolean = false,
        data: String = """["","base64"]""",
    ) = Json.parseToJsonElement("""{"owner":"$owner","executable":$executable,"data":$data}""").jsonObject

    private suspend fun refusal(destination: Address): String? =
        assertFailsWith<RefundException.AddressRequired>("$destination") { build(destination = destination) }.message

    @Test
    fun `refuses the mint, the reference and known programs without asking the node`() =
        runTest {
            val words =
                mapOf(
                    USDC.mint to "mint",
                    ORDER.reference to "reference",
                    SYSTEM to "program",
                    TOKEN to "program",
                    Address("MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr") to "program",
                    Address("SysvarRent111111111111111111111111111111111") to "program",
                    Address("1nc1nerator11111111111111111111111111111111") to "system address",
                )

            words.forEach { (destination, word) -> assertContains(refusal(destination).orEmpty(), word) }
            assertEquals(0, node.calls.size)
        }

    @Test
    fun `accepts only a destination that is absent or a plain wallet`() =
        runTest {
            val wallet = reference(90)
            assertEquals(wallet, build(destination = wallet).destinationOwner)
            node.accounts[wallet] = account(SYSTEM.base58)
            assertEquals(wallet, build(destination = wallet).destinationOwner)

            val tokenData = """{"program":"spl-token","parsed":{"type":"account","info":{}}}"""
            val refused =
                mapOf(
                    account(TOKEN.base58, data = tokenData) to "token account",
                    account(OTHER_MINT.base58) to "program",
                    account(SYSTEM.base58, executable = true) to "program",
                    account(SYSTEM.base58, data = """["AAAA","base64"]""") to "data",
                )
            refused.forEach { (state, word) ->
                node.accounts[wallet] = state
                assertContains(refusal(wallet).orEmpty(), word, message = state.toString())
            }
        }

    @Test
    fun `checks the payer of the transfer in the same way`() =
        runTest {
            node.accounts[PAYER] = account(TOKEN.base58)

            assertFailsWith<RefundException.AddressRequired> { build() }
        }

    @Test
    fun `builds nothing when the destination cannot be read`() =
        runTest {
            node.intercept = { method, first ->
                RpcHttpResponse(503, "").takeIf { method == "getAccountInfo" && first == PAYER.base58 }
            }

            assertFailsWith<RpcException.Unreachable> { build() }
        }

    @Test
    fun `equal refunds of two transfers are different bytes`() =
        runTest {
            val first = build(PAYMENT)
            val second = build(PAYMENT.copy(signature = sig("other")))

            assertFalse(first.transaction.contentEquals(second.transaction))
        }

    @Test
    fun `a transaction fits a packet whatever the order id`() =
        runTest {
            for (id in listOf("x".repeat(10_000), "a" + "\uD83D\uDE00".repeat(5_000))) {
                val long = order(id = id)
                val signature = Signature("5".repeat(88))
                val refund =
                    builder.build(long, PAYMENT.copy(signature = signature), usdc("1"), AlreadyRefunded(usdc("0")))

                val memo =
                    WireTransaction(refund.transaction)
                        .instructions
                        .last()
                        .data
                        .toByteArray()
                        .decodeToString()

                assertTrue(refund.transaction.size <= 1232, "${refund.transaction.size}")
                assertTrue(memo.startsWith("refund:" + id.take(20)) && memo.endsWith(":$signature"), memo)
                assertFalse('\uFFFD' in memo || '?' in memo, memo)
            }
        }
}
