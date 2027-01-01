package io.github.antik21.arrivals.refund

import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MERCHANT
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.OTHER_MINT
import io.github.antik21.arrivals.PAYER
import io.github.antik21.arrivals.PAYER_ATA
import io.github.antik21.arrivals.Programs
import io.github.antik21.arrivals.Row
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.USDC
import io.github.antik21.arrivals.copy
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.reference
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.rpc.RpcHttpResponse
import io.github.antik21.arrivals.sig
import io.github.antik21.arrivals.usdc
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

internal const val MEMO = "refund:order-1:paid"

class RefundFinderTest {
    private val node = FakeNode()
    private val query = SentRefundQuery(MERCHANT, USDC, PAYER, usdc("2.5"), MEMO, START, emptySet())

    private suspend fun find(
        query: SentRefundQuery = this.query,
        before: String? = null,
        pageSize: Int = 1000,
        maxPages: Int = 5,
    ) = RefundFinder(node.client(), pageSize, maxPages).find(query, before)

    private fun RefundSearch.signatures() = assertIs<RefundSearch.Found>(this).refunds.map { it.signature.name }

    @Test
    fun `finds the refund and says how settled it is`() =
        runTest {
            node.add(sent("final"))
            node.add(sent("confirmed", memos = listOf("wallet", MEMO)), final = false)

            val found = assertIs<RefundSearch.Found>(find())

            assertNull(found.unfinished)
            assertEquals(
                listOf("confirmed" to Confirmation.Confirmed, "final" to Confirmation.Finalized),
                found.refunds.map { it.signature.name to it.confirmation },
            )
        }

    @Test
    fun `a memo alone proves nothing`() =
        runTest {
            val stranger = reference(70)
            listOf(
                sent("failed", failed = true),
                sent("less", units = 2_499_999),
                sent("more", units = 2_500_001),
                sent("shaved", received = 2_499_999),
                sent(
                    "fee on top",
                    units = 2_600_000,
                    received = 2_500_000,
                    instructions = listOf(transfer(MERCHANT_ATA, PAYER_ATA)),
                ),
                sent("our account given away", ownerAfter = stranger),
                sent(
                    "our account taken over",
                    owner = stranger,
                    ownerAfter = MERCHANT,
                    authority = MERCHANT,
                    signers = setOf(MERCHANT),
                ),
                sent("destination owned by another", toOwner = stranger),
                sent("other mint", mint = OTHER_MINT),
                sent("other destination", to = reference(71), toOwner = stranger),
                sent("moved by a delegate", authority = stranger, signers = setOf(MERCHANT, stranger)),
                sent("someone else's money", from = reference(72), owner = stranger),
                sent("forged by the payer", from = reference(73), owner = PAYER, signers = setOf(PAYER, MERCHANT)),
            ).forEach(node::add)
            // Only listed because it touches our account; it moves nothing of ours.
            node.add(
                FakeTransaction(
                    signature = "bystander",
                    extraKeys = listOf(MERCHANT_ATA),
                    signers = setOf(MERCHANT),
                    memos = listOf(MEMO),
                ),
            )

            assertEquals(RefundSearch.NothingSeen(null), find())
        }

    @Test
    fun `does not read transactions with another memo or an excluded signature`() =
        runTest {
            node.add(sent("first"))
            node.add(sent("second"))
            node.add(sent("unrelated", memos = listOf("$MEMO ")))

            assertEquals(listOf("first"), find(query.copy(earlierRefunds = setOf(sig("second")))).signatures())
            assertEquals(1, node.calls.count { it.first == "getTransaction" })
        }

    @Test
    fun `stops at history older than the earliest time, with room for the clock`() =
        runTest {
            node.add(sent("old", blockTime = START.epochSecond - 601))
            node.add(sent("slow clock", blockTime = START.epochSecond - 599))

            assertEquals(
                listOf("slow clock"),
                find(pageSize = 1, maxPages = 2).also { assertNull(it.unfinished) }.signatures(),
            )
        }

    @Test
    fun `says when the page limit ended the read, and goes on from there`() =
        runTest {
            node.add(sent("wanted"))
            repeat(3) { node.add(sent("noise$it", memos = emptyList())) }

            val first = assertIs<RefundSearch.NothingSeen>(find(pageSize = 1, maxPages = 2))

            val stop = assertNotNull(first.unfinished)
            assertNull(stop.failure)
            val second = find(before = stop.resumeBefore, pageSize = 1, maxPages = 5)
            assertNull(second.unfinished)
            assertEquals(listOf("wanted"), second.signatures())
        }

    @Test
    fun `keeps what it found when the node stops answering`() =
        runTest {
            node.add(sent("older"))
            node.add(sent("newer"))
            node.intercept = { method, first ->
                RpcHttpResponse(429, "").takeIf { method == "getTransaction" && first == "older" }
            }

            val search = find()

            assertEquals(listOf("newer"), search.signatures())
            val cursor = search.unfinished?.resumeBefore
            node.intercept = { _, _ -> null }
            assertEquals(listOf("older"), find(before = cursor).signatures())
            node.intercept = { method, first ->
                RpcHttpResponse(429, "").takeIf { method == "getTransaction" && first == "older" }
            }
            assertIs<RpcException.RateLimited>(search.unfinished?.failure)
        }

    @Test
    fun `a history that cannot be read is unfinished, not empty`() =
        runTest {
            node.intercept = { method, _ -> RpcHttpResponse(503, "").takeIf { method == "getSignaturesForAddress" } }

            val search = assertIs<RefundSearch.NothingSeen>(find(before = "1:7:somewhere"))

            assertEquals("1:7:somewhere", search.unfinished?.resumeBefore)
            assertIs<RpcException.Unreachable>(search.unfinished?.failure)
        }

    @Test
    fun `the memo is the one the builder writes`() =
        runTest {
            assertEquals("refund:order-1:${sig("sig")}", refundMemo(order(), sig("sig")))
        }

    @Test
    fun `refuses a query that could match anything`() {
        assertFailsWith<IllegalArgumentException> { query.copy(amount = usdc("0")) }
        assertFailsWith<IllegalArgumentException> { query.copy(amount = TokenAmount.parse("2.5", 9)) }
        assertFailsWith<IllegalArgumentException> { query.copy(destination = MERCHANT) }
        assertFailsWith<IllegalArgumentException> { query.copy(memo = " ") }
    }

    @Test
    fun `a later page from a lagging node is not the end of history`() =
        runTest {
            node.add(sent("wanted"))
            node.add(sent("noise", memos = emptyList()))
            var pages = 0
            node.lagging = { method, _ -> method == "getSignaturesForAddress" && ++pages == 2 }

            val search = find(pageSize = 1)

            val cursor = assertNotNull(assertNotNull(search.unfinished).resumeBefore)
            assertIs<RpcException>(search.unfinished?.failure)
            node.lagging = { method, _ -> method == "getSignaturesForAddress" }
            assertEquals(cursor, find(before = cursor).unfinished?.resumeBefore)
            node.lagging = { _, _ -> false }
            assertEquals(listOf("wanted"), find(before = cursor).signatures())
        }

    @Test
    fun `a cursor the node does not know starts the next read from the newest`() =
        runTest {
            node.add(sent("wanted"))

            val search = find(before = "1:100:forgotten")

            assertNull(assertNotNull(search.unfinished).resumeBefore)
            assertIs<RpcException.NodeError>(search.unfinished?.failure)
        }

    @Test
    fun `a stored cursor this version cannot read means from the newest again`() =
        runTest {
            node.add(sent("wanted"))

            for (stored in listOf("somewhere", "7:old", "2:7:newer", "1:x:wanted", "1:7: ", "")) {
                assertEquals(listOf("wanted"), find(before = stored).signatures(), "'$stored'")
            }
        }

    @Test
    fun `a candidate the node cannot serve is reported, and older ones are still read`() =
        runTest {
            node.add(sent("wanted"))
            node.add(sent("poisoned"))
            node.intercept = { method, first ->
                FakeNode.answer(JsonNull).takeIf { method == "getTransaction" && first == "poisoned" }
            }

            val search = find()

            assertEquals(listOf("wanted"), search.signatures())
            assertEquals(UnfinishedRead(null, null, setOf(sig("poisoned"))), search.unfinished)
        }

    @Test
    fun `money of ours that went elsewhere is no refund even if the destination got the same sum`() =
        runTest {
            val third = reference(90)
            node.add(
                FakeTransaction(
                    signature = "mixed",
                    rows =
                        listOf(
                            Row(MERCHANT_ATA, MERCHANT, "90000000", "87500000"),
                            Row(third, third, "0", "2500000"),
                            Row(reference(91), reference(92), "2500000", "0"),
                            Row(PAYER_ATA, PAYER, "0", "2500000"),
                        ),
                    signers = setOf(MERCHANT, reference(92)),
                    memos = listOf(MEMO),
                    instructions =
                        listOf(
                            transfer(MERCHANT_ATA, third),
                            transfer(reference(91), PAYER_ATA, reference(92)),
                        ),
                ),
            )

            // The destination was paid from another account of ours, while this one paid somebody else.
            node.add(
                FakeTransaction(
                    signature = "other account of ours",
                    rows =
                        listOf(
                            Row(MERCHANT_ATA, MERCHANT, "90000000", "87500000"),
                            Row(third, third, "0", "2500000"),
                            Row(reference(93), MERCHANT, "2500000", "0"),
                            Row(PAYER_ATA, PAYER, "0", "2500000"),
                        ),
                    signers = setOf(MERCHANT),
                    memos = listOf(MEMO),
                    instructions = listOf(transfer(MERCHANT_ATA, third), transfer(reference(93), PAYER_ATA)),
                ),
            )

            assertEquals(RefundSearch.NothingSeen(null), find())
        }

    @Test
    fun `wants one transfer instruction of the token program with the whole amount`() =
        runTest {
            val half = transfer(MERCHANT_ATA, PAYER_ATA, units = 1_250_000)
            node.add(sent("in halves", instructions = listOf(half, half)))
            node
                .add(
                    sent(
                        "other program",
                        instructions = listOf(transfer(MERCHANT_ATA, PAYER_ATA, program = Programs.SYSTEM)),
                    ),
                )
            node
                .add(
                    sent(
                        "not a transfer",
                        instructions = listOf(transfer(MERCHANT_ATA, PAYER_ATA, type = "approveChecked")),
                    ),
                )

            assertEquals(RefundSearch.NothingSeen(null), find())
        }

    @Test
    fun `counts a plain transfer and one made by a program on our behalf`() =
        runTest {
            node.add(sent("plain", instructions = listOf(transfer(MERCHANT_ATA, PAYER_ATA, type = "transfer"))))
            node.add(sent("inner", instructions = emptyList(), inner = listOf(transfer(MERCHANT_ATA, PAYER_ATA))))

            assertEquals(listOf("inner", "plain"), find().signatures())
        }

    @Test
    fun `an entry without a block time does not end the read`() =
        runTest {
            node.add(sent("wanted"))
            node.add(sent("untimed", blockTime = null))

            assertEquals(listOf("untimed", "wanted"), find(pageSize = 1).signatures())
        }

    @Test
    fun `does not spend a request on a failed transaction`() =
        runTest {
            node.add(sent("failed", failed = true))

            find()

            assertEquals(0, node.calls.count { it.first == "getTransaction" })
        }

    @Test
    fun `searches no other cluster`() =
        runTest {
            node.genesis = node.genesis.reversed()

            val search = assertIs<RefundSearch.NothingSeen>(find())

            assertIs<RpcException.WrongCluster>(search.unfinished?.failure)
        }

    @Test
    fun `resuming through random failures and short pages finds each refund exactly once`() =
        runTest {
            for (seed in 0 until 300) {
                val random = Random(seed)
                val chain = FakeNode()
                val wanted = mutableListOf<String>()
                repeat(random.nextInt(12)) {
                    val time = listOf(null, START.epochSecond).random(random)
                    val ours = random.nextBoolean()
                    chain.add(sent("s$it", blockTime = time, memos = if (ours) listOf(MEMO) else emptyList()))
                    if (ours) wanted += "s$it"
                }
                chain.pageCap = 1 + random.nextInt(4)
                chain.intercept = { method, _ ->
                    RpcHttpResponse(429, "").takeIf { method != "getGenesisHash" && random.nextInt(4) == 0 }
                }
                val client = chain.client()
                client.verifyCluster()
                val finder = RefundFinder(client, 1 + random.nextInt(4), 1 + random.nextInt(3))
                val seen = mutableListOf<String>()
                var cursor: String? = null
                var calls = 0
                do {
                    check(++calls < 500) { "seed $seed does not finish" }
                    val search = finder.find(query, cursor)
                    seen += (search as? RefundSearch.Found)?.refunds?.map { it.signature.name }.orEmpty()
                    cursor = search.unfinished?.resumeBefore ?: cursor
                } while (search.unfinished != null)

                assertEquals(wanted.asReversed(), seen, "seed $seed")
            }
        }
}
