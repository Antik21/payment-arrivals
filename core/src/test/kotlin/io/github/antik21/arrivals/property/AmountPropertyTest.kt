package io.github.antik21.arrivals.property

import io.github.antik21.arrivals.FakeNode
import io.github.antik21.arrivals.MERCHANT
import io.github.antik21.arrivals.PAYER
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.copy
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.order
import io.github.antik21.arrivals.refund.AlreadyRefunded
import io.github.antik21.arrivals.refund.RefundBuilder
import io.github.antik21.arrivals.refund.RefundException
import io.github.antik21.arrivals.refund.WireTransaction
import io.github.antik21.arrivals.request.TransferRequest
import io.github.antik21.arrivals.request.toTransferRequest
import io.github.antik21.arrivals.sig
import kotlinx.coroutines.test.runTest
import java.util.Locale
import kotlin.random.Random
import kotlin.random.nextULong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val SEED = 8

/** Random values with the edges of u64 over-represented. */
private fun Random.units(): ULong =
    when (nextInt(5)) {
        0 -> ULong.MAX_VALUE - nextInt(3).toUInt()
        1 -> nextInt(1, 4).toULong()
        2 -> nextULong(1u, 1_000_000_000u)
        else -> nextULong(1u, ULong.MAX_VALUE)
    }

class AmountPropertyTest {
    /** R8: with a decimal comma locale, which must not leak into the text. */
    @Test
    fun `amounts survive text and URI unchanged`() {
        val saved = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            val random = Random(SEED)
            repeat(3_000) {
                val decimals = if (random.nextInt(10) == 0) random.nextInt(0, 256) else random.nextInt(0, 20)
                val amount = TokenAmount(random.units(), decimals)
                val order = order()
                val priced = order.copy(token = Token(order.token.mint, decimals, order.token.symbol), amount = amount)

                val uri = priced.toTransferRequest().toUri()
                val text = TransferRequest.parse(uri).amount!!

                assertEquals(amount, TokenAmount.parse(amount.toDecimalString(), decimals), "seed $SEED, $amount")
                assertEquals(amount, TokenAmount.parse(text, decimals), "seed $SEED, $uri")
            }
        } finally {
            Locale.setDefault(saved)
        }
    }

    /** R6: the builder enforces the limit against what the application says it already refunded. */
    @Test
    fun `refunds of one transfer never add up to more than it delivered`() =
        runTest {
            val random = Random(SEED)
            val builder = RefundBuilder(FakeNode().client())
            val order = order()
            repeat(40) { round ->
                val delivered = TokenAmount(random.units(), order.token.decimals)
                val transfer =
                    ObservedTransfer(
                        signature = sig("a"),
                        recipient = MERCHANT,
                        asset = Asset.SplToken(order.token.mint, associated = true),
                        amount = delivered,
                        accountKeys = setOf(order.reference),
                        payer = PAYER,
                        slot = 1,
                        position = 0,
                        blockTime = null,
                        confirmation = Confirmation.Finalized,
                        foundVia = setOf(order.reference),
                    )
                var refunded = 0uL
                repeat(6) {
                    val left = delivered.baseUnits - refunded
                    val asked =
                        when (random.nextInt(4)) {
                            0 -> left
                            1 -> if (left == ULong.MAX_VALUE) left else left + 1u
                            2 -> random.units()
                            else -> if (left == 0uL) 0uL else random.nextULong(0u, left)
                        }
                    val built =
                        try {
                            val amount = TokenAmount(asked, order.token.decimals)
                            val before = AlreadyRefunded(TokenAmount(refunded, order.token.decimals))
                            builder.build(order, transfer, amount, before)
                        } catch (_: RefundException.NotRefundable) {
                            null
                        } catch (_: IllegalArgumentException) {
                            assertEquals(0uL, asked, "seed $SEED round $round")
                            null
                        }
                    assertEquals(asked in 1uL..left, built != null, "seed $SEED round $round: $asked of $left")
                    if (built != null) {
                        val data = WireTransaction(built.transaction).instructions.first { it.data.size == 10 }.data
                        val sent = (8 downTo 1).fold(0uL) { total, i -> (total shl 8) or data[i].toUByte().toULong() }
                        assertEquals(asked, sent)
                        refunded += sent
                    }
                    assertTrue(refunded <= delivered.baseUnits)
                }
            }
        }
}
