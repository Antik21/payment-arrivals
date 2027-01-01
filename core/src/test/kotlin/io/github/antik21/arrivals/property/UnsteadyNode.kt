package io.github.antik21.arrivals.property

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.rateLimited
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import java.io.IOException
import kotlin.random.Random

private const val PRICE = 10_000_000L
private const val BEFORE_THE_ORDERS = 5

internal class Payment(
    val signature: String,
    val slot: Long,
    val time: Long,
    val references: List<Address>,
    val units: Long = PRICE,
) {
    fun transaction(
        at: Long = slot,
        amount: Long = units,
    ): FakeTransaction = payment(signature, amount, references, slot = at, blockTime = time)
}

/** The chain as it is: some transfers from before the orders, then payments, all of them final. */
internal class TestChain(
    private val random: Random,
    private val orders: List<PaymentOrder>,
) {
    val payments =
        MutableList(BEFORE_THE_ORDERS) {
            Payment("h$it", it + 1L, START.epochSecond - 7200 + it, emptyList())
        }

    /** How many payments every node has had the time to see. */
    private var seenByAll = payments.size
    private var count = 0

    val old: List<Payment> get() = payments.take(seenByAll)

    val recent: Int get() = payments.size - seenByAll

    fun grow() {
        seenByAll = payments.size
        repeat(random.nextInt(0, 3)) {
            val slot = 10L + 2 * count
            val references = orders.filter { random.nextBoolean() }.map { it.reference }
            payments += Payment("p${++count}", slot, START.epochSecond + slot, references)
        }
    }

    fun settle() {
        seenByAll = payments.size
    }
}

/**
 * One node's view of the chain. Before any request it may fail, fall behind or change forks. How much history it
 * keeps changes only between scans: a node tells that in a request of its own, about itself.
 */
internal class UnsteadyNode(
    private val chain: TestChain,
    private val random: Random,
    private val hits: Hits,
) {
    val node = FakeNode()
    private var steady = false
    private var dead = false

    /** History pages answered per scan before the node refuses; 0 is no limit. */
    private var quota = 0
    private var pages = 0
    private var refusal = 0
    private var first: Payment? = null

    init {
        node.intercept = { method, _ ->
            when {
                dead -> RpcHttpResponse(401, "")
                quota > 0 && method == "getSignaturesForAddress" && ++pages > quota -> refuse()
                steady -> null
                else -> disturb()
            }
        }
    }

    /** Called between scans, so that the chain's news reach a node that does not change on its own. */
    fun change() {
        limit(oneIn = 4)
        first = if (random.nextInt(3) == 0) chain.payments[random.nextInt(chain.payments.size)] else null
        node.forgetsQuietly = random.nextBoolean()
        node.firstBlock = first?.slot ?: 0
        node.firstBlockTime = first?.time ?: 0
        if (first.let { it != null && it.time > START.epochSecond }) hits.hit("short history")
        reshape()
    }

    /** From now on answers everything it has, which is the chain from [from] on. */
    fun holdStill(from: Payment?) {
        steady = true
        limit(oneIn = 2)
        node.pageCap = Int.MAX_VALUE
        node.forgetsQuietly = false
        node.firstBlock = from?.slot ?: 0
        node.firstBlockTime = from?.time ?: 0
        // A real chain's slot passes any a fork has shown.
        val tip = FakeTransaction("tip", slot = 1_000)
        node.replaceChain(chain.payments.map { it.transaction() to true } + (tip to true))
    }

    fun newScan() {
        pages = 0
    }

    private fun limit(oneIn: Int) {
        quota = if (random.nextInt(oneIn) == 0) random.nextInt(1, 4) else 0
        refusal = random.nextInt(3)
        if (quota > 0) hits.hit("a few pages a scan")
    }

    private fun refuse(): RpcHttpResponse =
        when (refusal) {
            0 -> rateLimited(1)
            1 -> RpcHttpResponse(503, "")
            else -> throw IOException("timeout")
        }

    fun die() {
        dead = true
    }

    private fun disturb(): RpcHttpResponse? {
        if (random.nextInt(8) == 0) reshape()
        return when (random.nextInt(30)) {
            0, 1 -> rateLimited(1).also { hits.hit("429") }
            2 -> RpcHttpResponse(503, "").also { hits.hit("503") }
            3 -> RpcHttpResponse(401, "").also { hits.hit("401") }
            4 -> RpcHttpResponse(200, "{")
            5 -> FakeNode.rpcError(-32016, "Minimum context slot has not been reached")
            6, 7 -> throw IOException("timeout").also { hits.hit("silent") }
            else -> null
        }
    }

    private fun reshape() {
        val behind = if (random.nextInt(4) == 0) random.nextInt(0, chain.recent + 1) else 0
        if (behind > 0) hits.hit("behind")
        val seen = chain.payments.dropLast(behind)
        val forked = random.nextInt(4) == 0
        if (forked) hits.hit("fork")
        val view =
            seen.mapIndexed { index, payment ->
                val fresh = index >= chain.old.size
                when {
                    // Another block with something else under the same signature, not final there.
                    forked && fresh -> payment.transaction(payment.slot + 1, 2 * PRICE) to false

                    else -> payment.transaction() to (!fresh || random.nextBoolean())
                }
            }
        node.replaceChain(view)
        node.pageCap = random.nextInt(1, 4)
    }
}
