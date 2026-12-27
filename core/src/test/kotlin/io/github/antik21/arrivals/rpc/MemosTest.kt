package io.github.antik21.arrivals.rpc

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MemosTest {
    // As Agave formats them: the length counts UTF-8 bytes, several memos are joined.
    private fun node(memos: List<String>) = memos.joinToString("; ") { "[${it.encodeToByteArray().size}] $it" }

    @Test
    fun `reads one and several memos by their byte length`() {
        assertEquals(listOf("refund:a:b"), parseMemos("[10] refund:a:b"))
        assertEquals(listOf("🦖", "a; [1] b", ""), parseMemos("[4] 🦖; [8] a; [1] b; [0] "))
    }

    @Test
    fun `refuses anything that is not exactly that`() {
        listOf(
            "",
            "refund",
            "[] a",
            "[1]a",
            "[2] a",
            "[1] ab",
            "[1] a;[1] b",
            "[1] axx[1] b",
            "[1] a, [1] b",
            "[1] a; ",
            "[+1] a",
            "[-1] a",
            "[01] a",
            "[99999999999999999999] a",
            "[1] 🦖",
            " [1] a",
        ).forEach { assertNull(parseMemos(it), it) }
    }

    @Test
    fun `whatever a node sends is read back or refused, never misread`() {
        val alphabet = listOf("a", "0", " ", ";", "[", "]", "; ", "[1] ", "é", "🦖", "\n")
        for (seed in 0 until 3000) {
            val random = Random(seed)

            fun text() = List(random.nextInt(8)) { alphabet.random(random) }.joinToString("")
            val memos = List(1 + random.nextInt(4)) { text() }
            assertEquals(memos, parseMemos(node(memos)), "seed $seed")

            val noise = List(random.nextInt(12)) { alphabet.random(random) }.joinToString("")
            val parsed = parseMemos(noise)
            assertEquals(noise, parsed?.let(::node) ?: noise, "seed $seed")
        }
    }
}
