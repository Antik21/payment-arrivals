package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.sample.format.singleLine
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SingleLineTest {
    @Test
    fun ordinaryAndRightToLeftTextStays() {
        assertEquals("Table 4, \u05E7\u05E4\u05D4", singleLine("Table 4, \u05E7\u05E4\u05D4"))
    }

    @Test
    fun noInputAddsALineOrReorders() {
        val random = Random(1)
        val alphabet = "a \n\r\t\u0085\u2028\u2029\u200F\u202E\u2067\u05D0"
        repeat(500) {
            val text = String(CharArray(random.nextInt(20)) { alphabet.random(random) })
            assertTrue(singleLine(text).all { it == 'a' || it == ' ' || it == '\u05D0' })
        }
    }
}
