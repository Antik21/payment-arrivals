package io.github.antik21.arrivals.localnet

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.associatedTokenAddress
import io.github.antik21.arrivals.copy
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.refund.AlreadyRefunded
import io.github.antik21.arrivals.refund.RefundBuilder
import io.github.antik21.arrivals.refund.RefundException
import io.github.antik21.arrivals.refund.RefundFinder
import io.github.antik21.arrivals.refund.RefundSearch
import io.github.antik21.arrivals.refund.RefundTransaction
import io.github.antik21.arrivals.refund.SentRefundQuery
import io.github.antik21.arrivals.refund.refundMemo
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.TransactionOutcome
import io.github.antik21.arrivals.rpc.transactionSignature
import kotlinx.coroutines.runBlocking
import org.junit.ClassRule
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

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
            val signed = sign(refund.transaction, listOf(shop.merchant))
            val signature = transactionSignature(signed).base58
            assertEquals(TransactionOutcome.StillPossible, outcome(signature, refund))
            assertEquals(signature, rpc.sendTransaction(signed).base58)
            network.awaitStatus(signature, "finalized")
            // The same bytes again are the safe retry: the balance changes once.
            assertEquals(signature, rpc.sendTransaction(signed).base58)
            network.awaitStatus(signature, "finalized")
            assertEquals(TransactionOutcome.Landed, outcome(signature, refund))
            assertEquals(paidByPayer + 5 * UNIT, network.balance(payer.address, network.usdc))
            assertEquals(0, network.balance(shop.merchant.address, network.usdc))
            assertFailsWith<RefundException.NotRefundable> {
                RefundBuilder(rpc).build(order, transfer, amount("0.000001"), AlreadyRefunded(amount("5")))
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
    fun `no refund is built to a mint or to a token account`(): Unit =
        runBlocking {
            val (_, payer, order, transfer) = paidShop("lost")
            val tokenAccount = associatedTokenAddress(payer.address, network.usdc.mint)

            listOf(network.usdc.mint, tokenAccount, order.reference).forEach { destination ->
                assertFailsWith<RefundException.AddressRequired>("$destination") {
                    build(order, transfer, "5", destination)
                }
            }
            // A token account made from a key pair is on the curve, so only reading it tells.
            val keyed = Keypair()
            network.send(
                Ix.createPlainTokenAccount(
                    payer.address,
                    keyed.address,
                    payer.address,
                    network.usdc.mint,
                    network.rent(165),
                ),
                payer,
                listOf(keyed),
            )
            assertFailsWith<RefundException.AddressRequired> { build(order, transfer, "5", keyed.address) }
        }

    @Test
    fun `a refund with a very long order id is accepted by the chain`(): Unit =
        runBlocking {
            val (shop, payer, order, transfer) = paidShop("\uD83D\uDE00".repeat(80))

            val refund = build(order, transfer, "5")
            network.land(sign(refund.transaction, listOf(shop.merchant)), commitment = "finalized")

            assertEquals(20 * UNIT, network.balance(payer.address, network.usdc))
        }

    @Test
    fun `a refund sent by the wallet itself is found by its memo, and a forged memo is not`(): Unit =
        runBlocking {
            val (shop, payer, order, transfer) = paidShop("found")
            val merchant = shop.merchant.address
            val memo = refundMemo(order, transfer.signature)
            val five = TokenAmount.parse("5", network.usdc.decimals)
            val query = SentRefundQuery.of(order, transfer, payer.address, five, emptySet())
            val finder = RefundFinder(rpc)
            assertEquals(RefundSearch.NothingSeen(null), finder.find(query))

            // Anyone can put the same memo next to the same accounts: here money moves the other way.
            val forgery = Ix.transfer(payer.address, merchant, network.usdc.mint, 5 * UNIT, 6, emptyList())
            network.send(listOf(forgery, Ix.memo(memo)), payer)
            val refund = build(order, transfer, "5")
            val first = network.land(sign(refund.transaction, listOf(shop.merchant)), commitment = "finalized")

            val found = assertIs<RefundSearch.Found>(finder.find(query))
            assertEquals(listOf(first), found.refunds.map { it.signature.base58 })
            assertEquals(Confirmation.Finalized, found.refunds.single().confirmation)
            assertNull(found.unfinished)
            assertEquals(
                RefundSearch.NothingSeen(null),
                finder.find(SentRefundQuery.of(order, transfer, payer.address, five, setOf(Signature(first)))),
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
            val signature = transactionSignature(signed).base58
            assertNotEquals(0, stale.lastValidBlockHeight)

            val settled =
                await("block height to pass ${stale.lastValidBlockHeight}", seconds = 300) {
                    runBlocking { outcome(signature, stale) }.takeIf { it != TransactionOutcome.StillPossible }
                }
            assertEquals(TransactionOutcome.DidNotLand, settled)
            assertFailsWith<RpcException.NodeError> { rpc.sendTransaction(signed) }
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
    ): RefundTransaction =
        RefundBuilder(rpc).build(order, transfer, amount(amount), AlreadyRefunded(amount("0")), destination)

    private suspend fun outcome(
        signature: String,
        refund: RefundTransaction,
    ): TransactionOutcome = rpc.transactionOutcome(Signature(signature), refund.lastValidBlockHeight)

    private fun amount(text: String): TokenAmount = TokenAmount.parse(text, 6)

    private companion object {
        @ClassRule
        @JvmField
        val network = LocalNetwork()
    }
}
