package io.github.antik21.arrivals.refund

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.MERCHANT
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.PAYER
import io.github.antik21.arrivals.PAYER_ATA
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.USDC
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.usdc
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val ORDER = order()
private val PAYMENT =
    ObservedTransfer(
        signature = "a",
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
    ) = builder.build(ORDER, transfer, usdc(amount), usdc(refunded), destination)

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
            assertEquals("refund:order-1", memo.data.toByteArray().decodeToString())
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

            listOf("4.000001" to "6", "10.000001" to "0", "1" to "10", "1" to "11", "0" to "0").forEach {
                assertFailsWith<RefundException.NotRefundable> { build(amount = it.first, refunded = it.second) }
            }
        }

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
            ).forEach { assertFailsWith<RefundException.NotRefundable> { build(it) } }
        }

    @Test
    fun `refuses a transfer that can still vanish`() =
        runTest {
            assertFailsWith<RefundException.NotRefundable> {
                build(PAYMENT.copy(confirmation = Confirmation.Confirmed))
            }
        }

    private companion object {
        val SYSTEM = Address("11111111111111111111111111111111")
        val TOKEN = Address("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA")
    }
}
