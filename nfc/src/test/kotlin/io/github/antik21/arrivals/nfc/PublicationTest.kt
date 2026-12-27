package io.github.antik21.arrivals.nfc

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PublicationTest {
    private var undone = 0

    @AfterTest
    fun tearDown() = PaymentTag.publish("solana:reset").close()

    private fun assertServes(uri: String?) {
        val expected = uri?.let(NdefFile::ofPaymentUri) ?: NdefFile.EMPTY
        assertContentEquals(expected, PublishedRequest.ndefFile)
    }

    private fun PaymentPublication.preferred(accepted: Boolean = true): Boolean =
        PublishedRequest.prefer(this, set = { accepted }, undo = { undone++ })

    @Test
    fun `closing the publication empties the tag`() {
        val publication = PaymentTag.publish("solana:a")
        assertServes("solana:a")

        publication.close()

        assertServes(null)
    }

    @Test
    fun `closing the older publication keeps the newer one`() {
        val first = PaymentTag.publish("solana:a")
        val second = PaymentTag.publish("solana:b")

        first.close()
        assertServes("solana:b")
        second.close()
        assertServes(null)
    }

    @Test
    fun `closing the newer publication does not bring the older one back`() {
        val first = PaymentTag.publish("solana:a")
        val second = PaymentTag.publish("solana:b")

        second.close()
        assertServes(null)
        first.close()
        assertServes(null)
    }

    @Test
    fun `closing twice leaves a later publication alone`() {
        val first = PaymentTag.publish("solana:a")
        first.close()
        PaymentTag.publish("solana:b")

        first.close()

        assertServes("solana:b")
    }

    @Test
    fun `two publications of one URI are still two`() {
        val first = PaymentTag.publish("solana:a")
        PaymentTag.publish("solana:a")

        first.close()

        assertServes("solana:a")
    }

    @Test
    fun `a refused URI keeps the previous publication current`() {
        val publication = PaymentTag.publish("solana:a")
        assertFailsWith<IllegalArgumentException> { PaymentTag.publish("https://example.com") }
        assertServes("solana:a")

        publication.close()

        assertServes(null)
    }

    @Test
    fun `closing the current publication drops the preference once`() {
        val publication = PaymentTag.publish("solana:a")
        assertTrue(publication.preferred())

        publication.close()
        publication.close()

        assertEquals(1, undone)
    }

    @Test
    fun `closing a superseded publication keeps the preference`() {
        val first = PaymentTag.publish("solana:a")
        first.preferred()
        val second = PaymentTag.publish("solana:b")

        first.close()
        assertEquals(0, undone)
        second.close()
        assertEquals(1, undone)
    }

    @Test
    fun `a publication that is not current cannot take the preference`() {
        val first = PaymentTag.publish("solana:a")
        val second = PaymentTag.publish("solana:b")
        assertFalse(first.preferred())
        second.close()

        assertFalse(second.preferred())
        assertEquals(0, undone)
    }

    @Test
    fun `a refused preference is not undone`() {
        val publication = PaymentTag.publish("solana:a")
        assertFalse(publication.preferred(accepted = false))

        publication.close()

        assertEquals(0, undone)
    }
}
