package io.github.antik21.arrivals.nfc

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Type4TagTest {
    private var content = NdefFile.ofPaymentUri(URI)
    private val tag = Type4Tag { content }

    private fun status(command: String): String = tag.process(hex(command)).status()

    private fun openNdef() {
        tag.send(Commands.selectApplication)
        tag.send(Commands.selectNdef)
    }

    @Test
    fun `the capability container describes a read-only mapping 2_0 tag`() {
        tag.send(Commands.selectApplication)
        tag.send(Commands.selectCc)

        assertEquals("000F2000FF00FF0406E1047FFF00FF", tag.send(Commands.read(0, 15)).hex())
    }

    @Test
    fun `a reader gets the published message`() {
        assertContentEquals(content.copyOfRange(2, content.size), tag.readMessage())
    }

    @Test
    fun `chunks of any size join into the same long message`() {
        content = NdefFile.ofPaymentUri(uriOfLength(1000))

        for (chunk in listOf(1, 7, 59, 254, 255)) {
            assertContentEquals(content.copyOfRange(2, content.size), tag.readMessage(chunk), "chunk $chunk")
        }
    }

    @Test
    fun `a response never exceeds MLe even when more is asked`() {
        content = NdefFile.ofPaymentUri(uriOfLength(600))
        openNdef()

        assertEquals(255, tag.send(Commands.read(0, 0)).size)
    }

    @Test
    fun `a read over the end returns what is left`() {
        openNdef()

        assertEquals(3, tag.send(Commands.read(content.size - 3, 200)).size)
    }

    @Test
    fun `an offset at or past the end is refused`() {
        openNdef()

        for (offset in listOf(content.size, 0x7FFF, 0x8000, 0xFFFF)) {
            assertEquals("6B00", tag.process(Commands.read(offset, 1)).status(), "offset $offset")
        }
    }

    @Test
    fun `reading needs a selected file`() {
        assertEquals("6986", status("00B0000002"))
        tag.send(Commands.selectApplication)

        assertEquals("6986", status("00B0000002"))
    }

    @Test
    fun `files are not found before the application is selected`() {
        assertEquals("6A82", status("00A4000C02E103"))
        assertEquals("6A82", status("00A4000C02E104"))
    }

    @Test
    fun `an unknown file is not found and leaves nothing selected`() {
        openNdef()

        assertEquals("6A82", status("00A4000C02E105"))
        assertEquals("6986", status("00B0000002"))
    }

    @Test
    fun `a SELECT of another AID ends the session should the system ever forward one`() {
        openNdef()

        assertEquals("6A82", status("00A4040007D276000085010000"))
        assertEquals("6986", status("00B0000002"))
    }

    @Test
    fun `select accepts the forms readers use`() {
        assertEquals("9000", status("00A4040007D2760000850101"))
        assertEquals("9000", status("00A4040C07D2760000850101"))
        assertEquals("9000", status("00A4000002E103"))
    }

    @Test
    fun `wrong select parameters are refused`() {
        assertEquals("6A86", status("00A4080002E103"))
        assertEquals("6A86", status("00A4000402E103"))
    }

    @Test
    fun `wrong lengths are refused`() {
        openNdef()

        val commands =
            listOf(
                "00A40400", // select without data
                "00A4040000", // select with Le only
                "00A4000C01E1", // one-byte file id
                "00A4000C03E10300", // three-byte file id
                "00A4040008D2760000850101", // Lc longer than the data
                "00A4040005D2760000850101", // Lc shorter than the data
                "00B00000", // read without Le
                "00B0000001AA02", // read with data
                "00B00000000100", // extended Le
            )
        for (command in commands) assertEquals("6700", status(command), command)
    }

    @Test
    fun `writing is not allowed and changes nothing`() {
        openNdef()

        assertEquals("6986", status("00D60000020000"))
        assertContentEquals(content.copyOfRange(2, content.size), tag.readSelectedMessage())
    }

    @Test
    fun `unknown instructions and classes are refused`() {
        assertEquals("6D00", status("00CA000000"))
        assertEquals("6E00", status("80A4040007D2760000850101"))
    }

    @Test
    fun `every truncation of a command gets a status word`() {
        val whole = Commands.selectApplication
        for (length in 0 until whole.size) {
            val response = Type4Tag { content }.process(whole.copyOfRange(0, length))
            assertEquals(2, response.size, "length $length")
        }
        for (length in 0..3) assertEquals("6700", tag.process(whole.copyOfRange(0, length)).status())
    }

    @Test
    fun `no input makes the tag throw`() {
        val random = Random(SEED)
        val headers = listOf("", "00A40400", "00A4000C", "00B0", "00D6").map(::hex)
        repeat(100_000) { round ->
            if (round % 50 == 0) openNdef()
            val command = headers.random(random) + random.nextBytes(random.nextInt(12))
            val response = tag.process(command)

            assertTrue(response.size in 2..257, command.hex())
        }
    }

    @Test
    fun `a session stops serving a request that was replaced`() {
        content = NdefFile.ofPaymentUri(uriOfLength(600))
        openNdef()
        tag.send(Commands.read(2, 100))

        content = NdefFile.ofPaymentUri(URI)

        assertEquals("6986", tag.process(Commands.read(102, 100)).hex())
        assertEquals("6986", status("00A4000C02E104"))
        assertEquals("6986", status("00B0000002"))
        assertContentEquals(content.copyOfRange(2, content.size), tag.readMessage())
    }

    @Test
    fun `a session stops serving a request that was cleared`() {
        openNdef()
        content = NdefFile.EMPTY

        assertEquals("6986", status("00A4000C02E104"))
        assertEquals("6986", status("00B0000002"))
        assertEquals(0, tag.readMessage().size)
    }

    @Test
    fun `a refused session stays refused when the old request returns`() {
        openNdef()
        val first = content
        content = NdefFile.EMPTY
        assertEquals("6986", status("00B0000002"))

        content = first

        assertEquals("6986", status("00B0000002"))
        assertEquals("6986", status("00A4000C02E104"))
    }

    @Test
    fun `the same request published again does not break a session`() {
        openNdef()
        val head = tag.send(Commands.read(0, 10))
        content = content.copyOf()

        assertContentEquals(head, tag.send(Commands.read(0, 10)))
        assertEquals("9000", status("00A4000C02E104"))
    }

    @Test
    fun `the capability container stays readable after the request changes`() {
        openNdef()
        content = NdefFile.EMPTY
        tag.send(Commands.selectCc)

        assertEquals(15, tag.send(Commands.read(0, 15)).size)
    }

    @Test
    fun `the next session after clearing is empty`() {
        tag.readMessage()
        content = NdefFile.EMPTY

        assertEquals(0, tag.readMessage().size)
    }

    @Test
    fun `deactivation forgets the session`() {
        openNdef()
        tag.reset()

        assertEquals("6986", status("00B0000002"))
        assertEquals("6A82", status("00A4000C02E104"))
    }

    private companion object {
        const val URI = "solana:mvines9iiHiQTysrwkJjGf2gb9Ex9jXJX8ns3qwf2kN?amount=1"
        const val SEED = 850101
    }
}
