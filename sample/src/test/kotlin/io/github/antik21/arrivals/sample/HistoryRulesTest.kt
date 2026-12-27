package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.model.AmountUi
import io.github.antik21.arrivals.sample.model.CheckUi
import io.github.antik21.arrivals.sample.model.OrderRowUi
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.present.formatClock
import io.github.antik21.arrivals.sample.present.formatDay
import io.github.antik21.arrivals.sample.ui.history.needsAttention
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HistoryRulesTest {
    /** A locale may join the two without a comma or write a comma inside the date. */
    @Test
    fun theDayAndTheTimeAreFormattedSeparately() {
        val instant = Instant.parse("2026-12-27T14:05:00Z")
        val before = Locale.getDefault()
        try {
            listOf(Locale.US, Locale.GERMANY, Locale.JAPAN, Locale.forLanguageTag("ru-RU")).forEach {
                Locale.setDefault(it)
                assertTrue("2026" in formatDay(instant, ZoneOffset.UTC), "$it")
                assertTrue("05" in formatClock(instant, ZoneOffset.UTC), "$it")
                assertFalse("2026" in formatClock(instant, ZoneOffset.UTC), "$it")
                assertFalse(":" in formatDay(instant, ZoneOffset.UTC), "$it")
            }
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun whatTheReceiverMustActOnIsMarked() {
        assertTrue(row(OrderStatusUi.PartiallyPaid("1 USDC", "2 USDC")).needsAttention())
        assertTrue(row(OrderStatusUi.Unknown, check = CheckUi.Failed).needsAttention())
        assertTrue(row(OrderStatusUi.Paid(finalized = true), issues = 1).needsAttention())
    }

    @Test
    fun whatMovesOnByItselfIsNot() {
        listOf(
            row(OrderStatusUi.AwaitingPayment),
            row(OrderStatusUi.Paid(finalized = false)),
            row(OrderStatusUi.Paid(finalized = true)),
            row(OrderStatusUi.Expired),
            row(OrderStatusUi.Unknown, check = CheckUi.First),
            row(OrderStatusUi.Unknown, check = CheckUi.Rechecking),
        ).forEach { assertFalse(it.needsAttention(), "${it.status} ${it.check}") }
    }

    private fun row(
        status: OrderStatusUi,
        issues: Int = 0,
        check: CheckUi = CheckUi.Current,
    ) = OrderRowUi("id", AmountUi("1.00", "USDC"), null, null, "27 Dec 2026", "14:05", status, issues, check)
}
