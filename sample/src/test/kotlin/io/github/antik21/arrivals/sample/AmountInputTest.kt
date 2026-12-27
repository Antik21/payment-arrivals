package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.sample.format.decimalText
import io.github.antik21.arrivals.sample.logic.AmountInput
import io.github.antik21.arrivals.sample.logic.AmountProblem
import io.github.antik21.arrivals.sample.logic.readAmount
import io.github.antik21.arrivals.sample.present.formatAmount
import java.util.Locale
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class AmountInputTest {
    private val locale = Locale.getDefault()

    @AfterTest
    fun restore() = Locale.setDefault(locale)

    private fun read(text: String) = readAmount(decimalText(text), 6)

    private fun units(value: ULong) = AmountInput.Valid(TokenAmount(value, 6))

    private fun invalid(problem: AmountProblem) = AmountInput.Invalid(problem)

    @Test
    fun whatCouldBeAThousandIsRefused() {
        for (text in listOf("1,000", "1.000", "12,500", "999.999", "01,000")) {
            assertEquals(invalid(AmountProblem.Ambiguous), read(text), text)
        }
        for (text in listOf("1,000.50", "1.000,5", "1,000,000", "1..5", "1.2.3")) {
            assertEquals(invalid(AmountProblem.Separators), read(text), text)
        }
        for (text in listOf("1 000", "1'000", "-1", "1e3", "١", ".5", ",", "abc")) {
            assertEquals(invalid(AmountProblem.NotANumber), read(text), text)
        }
    }

    @Test
    fun unambiguousTextIsReadExactlyInAnyLocale() {
        for (locale in listOf(Locale.US, Locale.GERMANY, Locale.forLanguageTag("ar-EG"))) {
            Locale.setDefault(locale)
            assertEquals(units(125_000u), read("0.125"))
            assertEquals(units(125_000u), read("0,125"))
            assertEquals(units(1_000_000_000u), read("1000"))
            assertEquals(units(1_000_000u), read("1.0000"))
            assertEquals(units(1_234_567_000u), read("1234,567"))
            assertEquals(units(2_500_000u), read("2,50"))
            assertEquals("2.50", formatAmount(TokenAmount(2_500_000u, 6)))
            assertEquals("0.000001", formatAmount(TokenAmount(1u, 6)))
        }
    }

    @Test
    fun limits() {
        assertEquals(AmountInput.Incomplete, read(""))
        assertEquals(AmountInput.Incomplete, read("0"))
        assertEquals(AmountInput.Incomplete, read("0."))
        assertEquals(AmountInput.Incomplete, read("12,"))
        assertEquals(invalid(AmountProblem.Zero), read("0.000000"))
        assertEquals(invalid(AmountProblem.Zero), read("00"))
        assertEquals(invalid(AmountProblem.TooManyDecimals), read("1.0000001"))
        assertEquals(units(ULong.MAX_VALUE), read("18446744073709.551615"))
        assertEquals(invalid(AmountProblem.TooLarge), read("18446744073709.551616"))
    }

    @Test
    fun whateverIsAcceptedIsTheAmountThatWasWritten() {
        val random = Random(11)
        repeat(20_000) {
            val text = String(CharArray(random.nextInt(1, 10)) { "0123456789012345.,  -".random(random) })
            val read = read(text) as? AmountInput.Valid ?: return@repeat
            val written = text.trim().replace(',', '.').toBigDecimal()
            assertEquals(0, written.compareTo(read.amount.toDecimalString().toBigDecimal()), text)
        }
    }
}
