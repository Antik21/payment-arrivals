package io.github.antik21.arrivals.nfc

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class PaymentTagServiceTest {
    private val service = PaymentTagService()

    @AfterTest
    fun tearDown() = PaymentTag.publish("solana:reset").close()

    private fun send(command: ByteArray): ByteArray = service.processCommandApdu(command, null)

    private fun readFile(): ByteArray {
        assertEquals("9000", send(Commands.selectApplication).status())
        assertEquals("9000", send(Commands.selectNdef).status())
        return send(Commands.read(0, 0xFF)).body()
    }

    @Test
    fun `the service serves the published request`() {
        val publication = PaymentTag.publish("solana:abc?amount=1")
        assertContentEquals(NdefFile.ofPaymentUri("solana:abc?amount=1"), readFile())

        publication.close()

        assertContentEquals(NdefFile.EMPTY, readFile())
    }

    @Test
    fun `deactivation ends the session`() {
        PaymentTag.publish("solana:a")
        readFile()

        service.onDeactivated(0)

        assertEquals("6986", send(Commands.read(0, 2)).status())
        assertEquals("6A82", send(Commands.selectNdef).status())
    }
}
