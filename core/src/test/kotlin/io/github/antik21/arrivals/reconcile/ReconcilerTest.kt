package io.github.antik21.arrivals.reconcile

import io.github.antik21.arrivals.MERCHANT
import io.github.antik21.arrivals.OTHER_MINT
import io.github.antik21.arrivals.PAYER
import io.github.antik21.arrivals.PaymentOrder
import io.github.antik21.arrivals.START
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.USDC
import io.github.antik21.arrivals.copy
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.name
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.reference
import io.github.antik21.arrivals.sig
import io.github.antik21.arrivals.usdc
import java.time.Instant
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val ORDER = order()
private val AFTER_EXPIRY = ORDER.expiresAt.plusSeconds(1)

private fun transfer(
    signature: String,
    amount: String,
    orders: List<PaymentOrder> = listOf(ORDER),
    slot: Long = 1,
    position: Int = 0,
    confirmation: Confirmation = Confirmation.Finalized,
    late: Boolean = false,
    asset: Asset = Asset.SplToken(USDC.mint, associated = true),
) = ObservedTransfer(
    signature = sig(signature),
    recipient = MERCHANT,
    asset = asset,
    amount = usdc(amount),
    accountKeys = orders.map { it.reference }.toSet() + MERCHANT,
    payer = PAYER,
    slot = slot,
    position = position,
    blockTime = if (late) AFTER_EXPIRY else START.plusSeconds(60),
    confirmation = confirmation,
    foundVia = setOf(ORDER.reference),
)

class ReconcilerTest {
    private fun reconcile(
        vararg transfers: ObservedTransfer,
        now: Instant = START,
        incomplete: Set<String> = emptySet(),
    ) = Reconciler.reconcile(listOf(ORDER), transfers.toList(), now, incomplete)

    private fun single(vararg transfers: ObservedTransfer) = reconcile(*transfers).orders.getValue(ORDER.id)

    @Test
    fun `awaits until the expiry instant has passed`() {
        assertEquals(OrderStatus.AwaitingPayment, reconcile(now = ORDER.expiresAt).orders.getValue(ORDER.id).status)
        assertEquals(OrderStatus.Expired, reconcile(now = AFTER_EXPIRY).orders.getValue(ORDER.id).status)
    }

    @Test
    fun `sums partial payments, also after expiry`() {
        val result = reconcile(transfer("a", "3"), transfer("b", "4"), now = AFTER_EXPIRY).orders.getValue(ORDER.id)

        assertEquals(OrderStatus.PartiallyPaid(usdc("7"), usdc("3")), result.status)
        assertEquals(emptyList(), result.issues)
    }

    @Test
    fun `is paid when parts reach the amount`() {
        val result = single(transfer("a", "3"), transfer("b", "7", slot = 2))

        assertEquals(OrderStatus.Paid(Confirmation.Finalized), result.status)
        assertEquals(emptyList(), result.issues)
    }

    @Test
    fun `is only confirmed until finalized transfers cover the amount`() {
        val confirmed = transfer("b", "7", slot = 2, confirmation = Confirmation.Confirmed)

        assertEquals(OrderStatus.Paid(Confirmation.Confirmed), single(transfer("a", "3"), confirmed).status)
    }

    @Test
    fun `flags the excess of the covering transfer`() {
        val result = single(transfer("a", "3"), transfer("b", "9", slot = 2))

        assertEquals(listOf<Issue>(Issue.Overpaid(sig("b"), usdc("2"))), result.issues)
        assertEquals(OrderStatus.Paid(Confirmation.Finalized), result.status)
    }

    @Test
    fun `calls later transfers duplicates, ordered by slot then position then signature`() {
        val duplicate = listOf<Issue>(Issue.DuplicatePayment(sig("z"), usdc("10")))

        assertEquals(duplicate, single(transfer("z", "10", slot = 2), transfer("a", "10", slot = 1)).issues)
        assertEquals(duplicate, single(transfer("z", "10", position = 1), transfer("a", "10")).issues)
        assertEquals(duplicate, single(transfer("z", "10"), transfer("a", "10")).issues)
    }

    @Test
    fun `counts late transfers and flags them`() {
        val result = single(transfer("a", "10", late = true))

        assertEquals(OrderStatus.Paid(Confirmation.Finalized), result.status)
        assertEquals(listOf<Issue>(Issue.LatePayment(sig("a"))), result.issues)
    }

    @Test
    fun `does not call a transfer late without a block time or at the expiry instant`() {
        val unknown = transfer("a", "5").copy(blockTime = null)
        val onTime = transfer("b", "5").copy(blockTime = ORDER.expiresAt)

        assertEquals(emptyList(), single(unknown, onTime).issues)
    }

    @Test
    fun `never pays with another asset`() {
        val sol = transfer("a", "10", asset = Asset.Sol).copy(amount = TokenAmount(10uL, 9))
        val mint = transfer("b", "10", asset = Asset.SplToken(OTHER_MINT, associated = true))
        val auxiliary = transfer("c", "10", asset = Asset.SplToken(USDC.mint, associated = false))

        val result = single(sol, mint, auxiliary)

        assertEquals(OrderStatus.AwaitingPayment, result.status)
        assertEquals(
            listOf<Issue>(
                Issue.WrongAsset(sig("a"), Asset.Sol, TokenAmount(10uL, 9)),
                Issue.WrongAsset(sig("b"), mint.asset, usdc("10")),
                Issue.WrongAsset(sig("c"), auxiliary.asset, usdc("10")),
            ),
            result.issues,
        )
    }

    @Test
    fun `credits a transaction naming two orders to neither`() {
        val second = order(id = "order-2", seed = 2)
        val shared = transfer("a", "10", orders = listOf(ORDER, second))

        val result = Reconciler.reconcile(listOf(ORDER, second), listOf(shared), START, emptySet())

        result.orders.values.forEach {
            assertEquals(OrderStatus.AwaitingPayment, it.status)
            assertEquals(listOf<Issue>(Issue.Ambiguous(sig("a"))), it.issues)
        }
        assertEquals(emptyList(), result.strayTransfers)
    }

    @Test
    fun `counts a signature once however often it is observed`() {
        val result = single(transfer("a", "5"), transfer("a", "5", confirmation = Confirmation.Confirmed))

        assertEquals(OrderStatus.PartiallyPaid(usdc("5"), usdc("5")), result.status)
    }

    @Test
    fun `takes the smaller of two disagreeing copies`() {
        val result = single(transfer("a", "10"), transfer("a", "1"))

        assertEquals(OrderStatus.PartiallyPaid(usdc("1"), usdc("9")), result.status)
    }

    @Test
    fun `does not depend on the order of the input`() {
        val second = order(id = "order-2", seed = 2)
        val transfers =
            listOf(
                transfer("a", "4"),
                transfer("b", "9", slot = 2),
                transfer("c", "1", orders = listOf(second)),
                transfer("d", "9", orders = emptyList()),
                transfer("e", "1", slot = 3, late = true),
            )
        val expected = Reconciler.reconcile(listOf(ORDER, second), transfers, START, emptySet())

        repeat(20) { seed ->
            val random = Random(seed)
            val actual =
                Reconciler.reconcile(
                    listOf(ORDER, second).shuffled(random),
                    transfers.shuffled(random),
                    START,
                    emptySet(),
                )
            assertEquals(expected, actual)
        }
    }

    @Test
    fun `suggests orders whose missing amount matches and attaches nothing`() {
        val second = order(id = "order-2", amount = "4", seed = 2)
        val paid = order(id = "order-3", amount = "7", seed = 3)
        val transfers =
            listOf(
                transfer("a", "3"),
                transfer("p", "7", orders = listOf(paid)),
                transfer("s", "7", orders = emptyList()),
                transfer("t", "4", orders = emptyList()).copy(accountKeys = setOf(reference(99))),
            )

        val result = Reconciler.reconcile(listOf(ORDER, second, paid), transfers, START, emptySet())

        assertEquals(
            listOf("s" to listOf(ORDER.id), "t" to listOf(second.id)),
            result.strayTransfers.map { it.transfer.signature.name to it.candidateOrderIds },
        )
        assertEquals(OrderStatus.PartiallyPaid(usdc("3"), usdc("7")), result.orders.getValue(ORDER.id).status)
    }

    @Test
    fun `money sent to another wallet under the reference is stray, not the order's`() {
        val elsewhere = transfer("a", "10").copy(recipient = PAYER)

        val result = reconcile(elsewhere)
        val outcome = result.orders.getValue(ORDER.id)

        assertEquals(OrderStatus.AwaitingPayment, outcome.status)
        assertEquals(emptyList(), outcome.issues)
        assertEquals(listOf(elsewhere), result.strayTransfers.map { it.transfer })
    }

    @Test
    fun `does not suggest an order created after the transfer`() {
        val order = order().copy(createdAt = START.plusMillis(500))

        fun candidates(blockTime: Instant) =
            Reconciler
                .reconcile(
                    listOf(order),
                    listOf(transfer("s", "10", orders = emptyList()).copy(blockTime = blockTime)),
                    START,
                    emptySet(),
                ).strayTransfers
                .single()
                .candidateOrderIds

        assertEquals(emptyList(), candidates(START.minusSeconds(61)))
        // The chain's clock runs a second or more behind the device's, so this can be a payment made just after.
        assertEquals(listOf(order.id), candidates(START.minusSeconds(1)))
        assertEquals(listOf(order.id), candidates(START.minusSeconds(60)))
    }

    @Test
    fun `copies that disagree about the payer have none`() {
        val copy = transfer("a", "10")

        assertEquals(null, single(copy, copy.copy(payer = MERCHANT)).transfers.single().payer)
        assertEquals(null, single(copy.copy(payer = null), copy).transfers.single().payer)
    }

    @Test
    fun `an incomplete scan is unknown rather than unpaid`() {
        fun status(vararg transfers: ObservedTransfer) =
            reconcile(*transfers, now = AFTER_EXPIRY, incomplete = setOf(ORDER.id)).orders.getValue(ORDER.id).status

        assertEquals(OrderStatus.Unknown, status())
        assertEquals(OrderStatus.Unknown, status(transfer("a", "3")))
        assertEquals(OrderStatus.Paid(Confirmation.Finalized), status(transfer("a", "10")))
    }

    @Test
    fun `sums near the u64 limit do not wrap`() {
        val huge = order().copy(amount = TokenAmount(ULong.MAX_VALUE, 6))
        val most = transfer("a", "1").copy(amount = TokenAmount(ULong.MAX_VALUE - 1uL, 6))
        val rest = transfer("b", "1").copy(amount = TokenAmount(5uL, 6), slot = 2)

        val result = Reconciler.reconcile(listOf(huge), listOf(most, rest), START, emptySet())

        assertEquals(OrderStatus.Paid(Confirmation.Finalized), result.orders.getValue(huge.id).status)
        assertEquals(
            listOf<Issue>(Issue.Overpaid(sig("b"), TokenAmount(4uL, 6))),
            result.orders.getValue(huge.id).issues,
        )
    }

    @Test
    fun `refuses orders that share an id or a reference`() {
        listOf(order(seed = 2), order(id = "order-2")).forEach {
            assertFailsWith<IllegalArgumentException> {
                Reconciler.reconcile(listOf(ORDER, it), emptyList(), START, emptySet())
            }
        }
    }

    @Test
    fun `a dropped transfer pays nothing and is not stray`() {
        val dropped = transfer("a", "10", confirmation = Confirmation.Dropped)

        assertEquals(OrderStatus.AwaitingPayment, single(dropped).status)
        assertEquals(
            emptyList(),
            reconcile(transfer("b", "1", orders = emptyList(), confirmation = Confirmation.Dropped)).strayTransfers,
        )
    }
}
