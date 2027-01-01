package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.refund.RefundSearch
import io.github.antik21.arrivals.refund.RefundTransaction
import io.github.antik21.arrivals.refund.SentRefund
import io.github.antik21.arrivals.refund.SentRefundQuery
import io.github.antik21.arrivals.refund.UnfinishedRead
import io.github.antik21.arrivals.rpc.TransactionOutcome
import io.github.antik21.arrivals.rpc.transactionSignature
import io.github.antik21.arrivals.sample.data.RoomRefundStore
import io.github.antik21.arrivals.sample.logic.ConnectResult
import io.github.antik21.arrivals.sample.logic.RefundChain
import io.github.antik21.arrivals.sample.logic.RefundFlow
import io.github.antik21.arrivals.sample.logic.RefundRecovery
import io.github.antik21.arrivals.sample.logic.RefundState
import io.github.antik21.arrivals.sample.logic.SignResult
import io.github.antik21.arrivals.sample.logic.TransferKey
import io.github.antik21.arrivals.sample.logic.Wallet
import io.github.antik21.arrivals.sample.logic.WalletProblem
import io.github.antik21.arrivals.sample.logic.history
import io.github.antik21.arrivals.sample.logic.open
import io.github.antik21.arrivals.sample.logic.settled
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val PAID = 10_000_000uL

/** A chain that shows refunds late, a wallet that does anything, and a person who answers at random. */
private class World(
    private val random: Random,
) : RefundChain,
    RefundRecovery,
    Wallet {
    private class Sent(
        val signature: String,
        val amount: ULong,
        val visibleAt: Int,
    )

    private val sent = mutableListOf<Sent>()
    private var asking = 0uL
    private var count = 0
    var step = 0

    /** Signatures the app was told of: it must never forget their money. */
    val told = mutableMapOf<String, ULong>()

    /** False after a search that did not read everything, until the next offer to sign. */
    var complete = true
    var onWallet: suspend () -> Unit = {}

    private fun leaves(
        signature: String,
        amount: ULong,
    ) {
        sent += Sent(signature, amount, step + random.nextInt(6))
    }

    private fun visible() = sent.filter { it.visibleAt <= step }

    override suspend fun build(
        order: PaymentOrder,
        transfer: ObservedTransfer,
        amount: TokenAmount,
        alreadyRefunded: TokenAmount,
        destination: Address?,
    ): RefundTransaction {
        asking = amount.baseUnits
        val message = byteArrayOf(9, (++count).toByte())
        return RefundTransaction(byteArrayOf(1) + ByteArray(64) + message, PAYER, amount, false, 500)
    }

    override suspend fun send(signed: ByteArray) {
        val signature = transactionSignature(signed).base58
        if (sent.none { it.signature == signature }) leaves(signature, asking)
    }

    override suspend fun connect() = ConnectResult.Problem(WalletProblem.NoWallet)

    override suspend fun sign(
        transaction: ByteArray,
        account: Address,
    ): SignResult {
        onWallet()
        val mine = "own$count"
        return when (random.nextInt(5)) {
            0 -> {
                SignResult.Signed(transaction.copyOf().also { it.fill(count.toByte(), 1, 65) })
            }

            1 -> {
                // The signature it names may not be the one that reached the chain.
                leaves(mine, asking)
                SignResult.Sent(if (random.nextBoolean()) mine else sig("bogus$count").base58)
            }

            2 -> {
                leaves(mine, asking)
                SignResult.Unanswered(WalletProblem.Timeout)
            }

            3 -> {
                SignResult.Unanswered(WalletProblem.Timeout)
            }

            else -> {
                SignResult.NotSigned(WalletProblem.Refused)
            }
        }
    }

    override suspend fun outcome(
        signature: String,
        lastValidBlockHeight: Long,
    ): TransactionOutcome {
        visible().firstOrNull { it.signature == signature }?.let {
            told[it.signature] = it.amount
            return TransactionOutcome.Landed
        }
        val onItsWay = sent.any { it.signature == signature }
        return when {
            onItsWay || random.nextInt(3) == 0 -> TransactionOutcome.StillPossible
            random.nextBoolean() -> TransactionOutcome.DidNotLand
            else -> TransactionOutcome.Undetermined
        }
    }

    override suspend fun find(
        query: SentRefundQuery,
        resumeBefore: String?,
    ): RefundSearch {
        if (random.nextInt(8) == 0) {
            complete = false
            return RefundSearch.NothingSeen(UnfinishedRead(null, null))
        }
        val found =
            visible().filter { it.amount == query.amount.baseUnits && Signature(it.signature) !in query.earlierRefunds }
        found.forEach { told[it.signature] = it.amount }
        if (found.isEmpty()) return RefundSearch.NothingSeen(null)
        return RefundSearch
            .Found(found.reversed().map { SentRefund(Signature(it.signature), Confirmation.Finalized, 1, null) }, null)
    }

    fun visibleSum(): ULong = visible().sumOf { it.amount }
}

@RunWith(RobolectricTestRunner::class)
internal class RefundPropertyTest {
    @Test
    fun settledPlusOpenIsNeverLessThanWhatLeftAndWasSeen() =
        runBlocking<Unit> {
            repeat(300) { round -> play(round) }
        }

    private suspend fun play(round: Int) {
        val random = Random(round)
        val database = openDatabase("property$round.db")
        val store = RoomRefundStore(database)
        val world = World(random)
        val clock = TestClock()
        var ids = 0
        val flow =
            RefundFlow(
                store,
                world,
                world,
                world,
                clock,
                { "r${++ids}" },
                orders = { listOf(order()) },
                transfers = { listOf(transfer()) },
            )
        val key = TransferKey(PAY1, WALLET)
        val history = StringBuilder()
        world.onWallet = {
            // At the moment money can leave again, everything visible is counted, unless that was said to be unsure.
            val counted = store.all().settled(key)
            if (world.complete) assertTrue(counted >= world.visibleSum(), "round $round, offered: $history")
        }
        repeat(25) {
            world.step++
            clock.advance(Duration.ofSeconds(random.nextLong(1, 400)))
            val open = store.all().open(key)
            val action = random.nextInt(4)
            history.append("$action ")
            when {
                action == 0 -> {
                    world.complete = true
                    val amount = usdc(1_000_000uL * random.nextInt(2, 5).toUInt())
                    flow.send(order(), transfer(), amount, null, store.all().history("o1"))
                }

                action == 1 && open != null -> {
                    flow.dismiss(open.id)
                }

                action == 2 && open != null -> {
                    flow.reportSent(open.id)
                }

                else -> {
                    flow.resolve()
                }
            }
            val records = store.all()
            val accounted =
                records.filter { it.state.isSettled || it.state.isOpen }.sumOf { it.amount.baseUnits }
            val left = world.told.values.sum()
            assertTrue(accounted >= left, "round $round: $accounted < $left after $history")
            val landed = records.filter { it.state == RefundState.Landed }.mapNotNull { it.signature }
            assertEquals(landed.distinct(), landed, "round $round: counted twice after $history")
            assertTrue(landed.containsAll(world.told.keys), "round $round: forgotten after $history")
        }
        database.close()
    }
}
