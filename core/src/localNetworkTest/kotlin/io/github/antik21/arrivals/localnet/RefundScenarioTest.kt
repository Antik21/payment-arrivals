package io.github.antik21.arrivals.localnet

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.refund.RefundBuilder
import io.github.antik21.arrivals.refund.RefundException
import io.github.antik21.arrivals.refund.RefundTransaction
import io.github.antik21.arrivals.rpc.SignatureStatus
import kotlinx.coroutines.runBlocking
import org.junit.ClassRule
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

/** The unsigned bytes of [RefundBuilder], signed by the merchant as their wallet would and sent to the node. */
class RefundScenarioTest {
    private val rpc by lazy { network.node.client() }

    @Test
    fun `a refund returns exactly the amount and is not built twice`(): Unit =
        runBlocking {
            val (shop, payer, order, transfer) = paidShop("full")
            val paidByPayer = network.balance(payer.address, network.usdc)!!

            val refund = build(order, transfer, "5")

            assertEquals(payer.address, refund.destinationOwner)
            assertEquals(false, refund.createsTokenAccount)
            val signature = network.land(sign(refund.transaction, listOf(shop.merchant)), commitment = "finalized")
            assertEquals(SignatureStatus.Finalized, rpc.signatureStatus(signature))
            assertEquals(paidByPayer + 5 * UNIT, network.balance(payer.address, network.usdc))
            assertEquals(0, network.balance(shop.merchant.address, network.usdc))
            assertFailsWith<RefundException.NotRefundable> {
                RefundBuilder(rpc).build(order, transfer, amount("0.000001"), amount("5"))
            }
            // The refund is the merchant's own transaction: it must not look like money that arrived.
            assertEquals(
                listOf(transfer.signature),
                shop
                    .scan()
                    .report.transfers
                    .map { it.signature },
            )
        }

    @Test
    fun `a partial refund to another wallet creates its token account`(): Unit =
        runBlocking {
            val (shop, _, order, transfer) = paidShop("third")
            val third = Keypair().address
            assertEquals(null, network.balance(third, network.usdc))

            val refund = build(order, transfer, "1.25", third)

            assertEquals(true, refund.createsTokenAccount)
            network.land(sign(refund.transaction, listOf(shop.merchant)), commitment = "finalized")
            assertEquals(1_250_000, network.balance(third, network.usdc))
            assertEquals(3_750_000, network.balance(shop.merchant.address, network.usdc))
        }

    @Test
    fun `a payment with a sponsored fee needs an address from the payer`(): Unit =
        runBlocking {
            val shop = Shop(network).open()
            val payer = network.wallet()
            val sponsor = network.wallet()
            network.fund(payer.address, network.usdc, 5 * UNIT)
            val order = shop.order("sponsored", "5")
            val signature =
                network.send(shop.walletInstructions(order, payer), sponsor, listOf(payer))
            val transfer = shop.scanFinalized(signature).transfer(signature)

            assertEquals(null, transfer.payer)
            assertFailsWith<RefundException.AddressRequired> { build(order, transfer, "5") }
            val refund = build(order, transfer, "5", payer.address)
            network.land(sign(refund.transaction, listOf(shop.merchant)), commitment = "finalized")
            assertEquals(5 * UNIT, network.balance(payer.address, network.usdc))
        }

    @Test
    fun `a refund that was never sent can be replaced once its blockhash is dead`(): Unit =
        runBlocking {
            val (shop, _, order, transfer) = paidShop("expired")
            val stale = build(order, transfer, "5")
            val signed = sign(stale.transaction, listOf(shop.merchant))
            val signature = base58(signed.copyOfRange(1, 65))
            assertNotEquals(0, stale.lastValidBlockHeight)

            await("block height to pass ${stale.lastValidBlockHeight}", seconds = 300) {
                runBlocking { rpc.blockHeight() }.takeIf { it > stale.lastValidBlockHeight }
            }

            assertEquals(SignatureStatus.Unknown, rpc.signatureStatus(signature))
            val refused = network.submit(signed)
            assertContains(refused["error"].toString(), "Blockhash not found")
            val fresh = build(order, transfer, "5")
            network.land(sign(fresh.transaction, listOf(shop.merchant)), commitment = "finalized")
            assertEquals(0, network.balance(shop.merchant.address, network.usdc))
        }

    private data class Paid(
        val shop: Shop,
        val payer: Keypair,
        val order: PaymentOrder,
        val transfer: ObservedTransfer,
    )

    private suspend fun paidShop(id: String): Paid {
        val shop = Shop(network).open()
        val payer = network.wallet()
        network.fund(payer.address, network.usdc, 20 * UNIT)
        val order = shop.order(id, "5")
        val signature = shop.pay(order, payer)
        return Paid(shop, payer, order, shop.scanFinalized(signature).transfer(signature))
    }

    private suspend fun build(
        order: PaymentOrder,
        transfer: ObservedTransfer,
        amount: String,
        destination: Address? = null,
    ): RefundTransaction = RefundBuilder(rpc).build(order, transfer, amount(amount), amount("0"), destination)

    private fun amount(text: String): TokenAmount = TokenAmount.parse(text, 6)

    // A signature is 64 bytes, twice what `Address` holds.
    private fun base58(bytes: ByteArray): String {
        val alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
        var value = java.math.BigInteger(1, bytes)
        val out = StringBuilder()
        val base = 58.toBigInteger()
        while (value.signum() > 0) {
            out.append(alphabet[value.mod(base).toInt()])
            value /= base
        }
        repeat(bytes.takeWhile { it == 0.toByte() }.size) { out.append('1') }
        return out.reverse().toString()
    }

    private companion object {
        @ClassRule
        @JvmField
        val network = LocalNetwork()
    }
}
