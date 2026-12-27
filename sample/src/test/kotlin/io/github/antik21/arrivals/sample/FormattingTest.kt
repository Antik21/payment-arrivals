package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.format.decimalText
import io.github.antik21.arrivals.sample.format.formatTimeLeft
import io.github.antik21.arrivals.sample.format.groupedKey
import io.github.antik21.arrivals.sample.format.shortenKey
import kotlin.test.Test
import kotlin.test.assertEquals

class FormattingTest {
    @Test
    fun timeLeft() {
        assertEquals("0:00", formatTimeLeft(-5))
        assertEquals("0:09", formatTimeLeft(9))
        assertEquals("14:33", formatTimeLeft(873))
        assertEquals("59:59", formatTimeLeft(3599))
        assertEquals("1:00:00", formatTimeLeft(3600))
        assertEquals("25:01:05", formatTimeLeft(90065))
    }

    @Test
    fun keysKeepBothEnds() {
        assertEquals("abc", shortenKey("abc"))
        assertEquals("abcdefghijklm", shortenKey("abcdefghijklm"))
        assertEquals("abcdef…ijklmn", shortenKey("abcdefghijklmn"))
    }

    @Test
    fun amountsAreWrittenWithAPoint() {
        assertEquals("2.50", decimalText("2,50"))
        assertEquals("2.50", decimalText("2.50"))
        // Two separators stay two, so that the parser rejects the text instead of guessing.
        assertEquals("1.000.50", decimalText("1,000.50"))
    }

    @Test
    fun aGroupedAddressIsStillThatAddress() {
        val key = "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU"
        val grouped = groupedKey(key)

        assertEquals(key, grouped.filterNot { it.isWhitespace() })
        assertEquals(2, grouped.lines().size)
        assertEquals("7xKX tg2C W87d 97TX JSDp bD5j", grouped.lines().first())
        assertEquals("", groupedKey(""))
        assertEquals("abc", groupedKey("abc"))
    }
}
