package io.github.antik21.arrivals.nfc

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class NdefFileTest {
    @Test
    fun `a short URI is one short URI record without a prefix code`() {
        assertEquals("000DD101095500" + "solana:a".encodeToByteArray().hex(), NdefFile.ofPaymentUri("solana:a").hex())
    }

    @Test
    fun `the short record ends at a 255 byte payload`() {
        val file = NdefFile.ofPaymentUri(uriOfLength(254))

        assertEquals("0103D101FF5500", file.copyOfRange(0, 7).hex())
        assertEquals(2 + 4 + 255, file.size)
    }

    @Test
    fun `a longer URI takes the long record with a four byte length`() {
        val file = NdefFile.ofPaymentUri(uriOfLength(255))

        assertEquals("0107C101000001005500", file.copyOfRange(0, 10).hex())
        assertContentEquals(uriOfLength(255).encodeToByteArray(), file.copyOfRange(10, file.size))
    }

    @Test
    fun `the longest URI fills the largest file`() {
        assertEquals(NdefFile.MAX_SIZE, NdefFile.ofPaymentUri(uriOfLength(32_757)).size)
        assertFailsWith<IllegalArgumentException> { NdefFile.ofPaymentUri(uriOfLength(32_758)) }
        assertFailsWith<IllegalArgumentException> { NdefFile.ofPaymentUri(uriOfLength(1_000_000)) }
    }

    @Test
    fun `only printable solana URIs are accepted`() {
        for (uri in listOf("", "solana:", "https://example.com", "solana:a b", "solana:кофе", "solana:a\n")) {
            assertFailsWith<IllegalArgumentException>(uri) { NdefFile.ofPaymentUri(uri) }
        }
        NdefFile.ofPaymentUri("SOLANA:a")
    }
}
