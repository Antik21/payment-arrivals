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
        for (text in listOf("1 000", "1'000", "-1", "1e3", "abc")) {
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
    fun theDigitsAndDecimalSeparatorOfOtherScriptsBecomePlainOnes() {
        val table =
            listOf(
                // Arabic-Indic, with its own decimal separator.
                "\u0661\u0662\u066B\u0665" to "12.5",
                // Extended Arabic-Indic, as Persian and Urdu keyboards type.
                "\u06F0\u066B\u06F1\u06F2\u06F5" to "0.125",
                // Devanagari, with a comma.
                "\u0967\u0968,\u096B" to "12.5",
                // Bengali, Thai and full width.
                "\u09EA" to "4",
                "\u0E57.\u0E50\u0E51" to "7.01",
                "\uFF11\uFF12" to "12",
                // Beyond the basic plane.
                "\uD835\uDFD1" to "3",
                // Mixed scripts are still one number.
                "1\u0662\u066B\u06F3" to "12.3",
                // Ambiguous and grouped text stays what it was.
                "\u0661\u066B\u0660\u0660\u0660" to "1.000",
                "\u0661\u066C\u0660\u0660\u0660" to "1\u066C000",
                "1\u00A0000" to "1\u00A0000",
                // Numbers that are not decimal digits, and other separators, are left to be refused.
                "\u00B2" to "\u00B2",
                "\u2460" to "\u2460",
                "\u4E94" to "\u4E94",
                "1\u00B75" to "1\u00B75",
                "1\uFF0E5" to "1\uFF0E5",
                "1\u060C5" to "1\u060C5",
            )
        for ((typed, plain) in table) {
            assertEquals(plain, decimalText(typed), typed)
        }
        assertEquals(invalid(AmountProblem.Ambiguous), read("\u0661\u066B\u0660\u0660\u0660"))
        assertEquals(invalid(AmountProblem.NotANumber), read("\u0661\u066C\u0660\u0660\u0660"))
        assertEquals(invalid(AmountProblem.NotANumber), read("\u00B2"))
    }

    @Test
    fun aLeadingSeparatorMeansZeroWhole() {
        assertEquals(units(500_000u), read(".5"))
        assertEquals(units(500_000u), read(",5"))
        assertEquals(units(500_000u), read(".500"))
        assertEquals(AmountInput.Incomplete, read("."))
        assertEquals(AmountInput.Incomplete, read(","))
        assertEquals(AmountInput.Incomplete, read(".0"))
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
            val written =
                text
                    .trim()
                    .replace(',', '.')
                    .let { if (it.startsWith('.')) "0$it" else it }
                    .toBigDecimal()
            assertEquals(0, written.compareTo(read.amount.toDecimalString().toBigDecimal()), text)
        }
    }
}
