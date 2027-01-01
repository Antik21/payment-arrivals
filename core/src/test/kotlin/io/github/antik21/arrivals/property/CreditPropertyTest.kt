package io.github.antik21.arrivals.property

import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MERCHANT
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.OTHER_MINT
import io.github.antik21.arrivals.PAYER
import io.github.antik21.arrivals.PAYER_ATA
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Row
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.USDC
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.Listing
import io.github.antik21.arrivals.detect.detectTransfers
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.reconcile.OrderStatus
import io.github.antik21.arrivals.reconcile.Reconciler
import io.github.antik21.arrivals.reconcile.reconcile
import io.github.antik21.arrivals.reference
import io.github.antik21.arrivals.sig
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

private const val SEEDS = 600

private class Sample(
    val transaction: FakeTransaction,
    val references: Set<PaymentOrder>,
    val ataGain: Long,
    val ownFunds: Long,
)

/** R1: whatever a transaction does with accounts, owners and mints, no order is credited more than its ATA gained. */
class CreditPropertyTest {
    private val orders = listOf(order(amount = "0.00003"), order(id = "order-2", amount = "0.00002", seed = 40))

    private fun sample(
        random: Random,
        signature: String,
    ): Sample {
        val accounts = listOf(MERCHANT_ATA, PAYER_ATA, reference(200), reference(201))
        val rows =
            accounts.filter { random.nextInt(3) > 0 }.map { account ->
                val usual = if (account == MERCHANT_ATA || account == reference(200)) MERCHANT else PAYER
                val owner = if (random.nextInt(4) == 0) listOf(MERCHANT, PAYER, null).random(random) else usual

                fun amount() = if (random.nextInt(6) == 0) null else random.nextLong(0, 40).toString()
                val before = amount()
                val mint = if (random.nextInt(6) == 0) OTHER_MINT else USDC.mint
                Row(account, owner, before, amount() ?: "0".takeIf { before == null }, mint)
            }
        val named = orders.filter { random.nextInt(3) == 0 }.toSet()
        val failed = random.nextInt(5) == 0
        val main = rows.firstOrNull { it.account == MERCHANT_ATA && it.owner == MERCHANT && it.mint == USDC.mint }
        val gain = main?.after?.let { it.toLong() - (main.before?.toLong() ?: 0) } ?: 0
        // Money the recipient moved between its own accounts did not arrive.
        val own =
            rows
                .filter { it.owner == MERCHANT && it.mint == USDC.mint }
                .sumOf { maxOf(0, (it.before?.toLong() ?: 0) - (it.after?.toLong() ?: 0)) }
        return Sample(
            FakeTransaction(signature, rows, named.map { it.reference }, failed = failed),
            named,
            if (failed) 0 else maxOf(gain - own, 0),
            if (failed || gain <= 0) 0 else own,
        )
    }

    @Test
    fun `credit never exceeds what the recipient's token account gained`() =
        runTest {
            var credits = 0
            var ownFunds = 0
            repeat(SEEDS) { seed ->
                val random = Random(seed)
                val samples = List(random.nextInt(1, 5)) { sample(random, "s$it") }
                ownFunds += samples.count { it.ownFunds > 0 && it.references.size == 1 }
                val transfers =
                    samples.flatMap {
                        val listing = Listing(sig(it.transaction.signature).base58, 0, Confirmation.Finalized, MERCHANT)
                        detectTransfers(it.transaction.json(), listing, setOf(MERCHANT))
                    }
                val result = Reconciler.reconcile(orders, transfers, START, emptySet())

                orders.forEach { order ->
                    val credited =
                        when (val status = result.orders.getValue(order.id).status) {
                            is OrderStatus.Paid -> order.amount.baseUnits.toLong()
                            is OrderStatus.PartiallyPaid -> status.received.baseUnits.toLong()
                            else -> 0
                        }
                    val gained = samples.filter { it.references == setOf(order) }.sumOf { it.ataGain }
                    assertTrue(credited <= gained, "seed $seed: ${order.id} credited $credited of $gained")
                    if (credited > 0) credits++
                }
            }
            assertTrue(credits > SEEDS / 20, "the generator credits too rarely to prove anything: $credits")
            assertTrue(ownFunds >= SEEDS / 30, "own funds and a gain met too rarely: $ownFunds")
        }
}
