package io.github.antik21.arrivals.nfc

/**
 * A read-only NFC Forum Type 4 Tag, mapping version 2.0. A session serves the [ndefFile] it found at
 * application SELECT, and nothing once the content has changed. Not thread-safe.
 */
internal class Type4Tag(
    private val ndefFile: () -> ByteArray,
) {
    private var sessionNdefFile: ByteArray? = null
    private var selected: ByteArray? = null
    private var withdrawn = false

    fun reset() {
        sessionNdefFile = null
        selected = null
        withdrawn = false
    }

    fun process(bytes: ByteArray): ByteArray {
        val command = CommandApdu.parse(bytes) ?: return StatusWord.WRONG_LENGTH.response()
        if (command.cla != CLA) return StatusWord.CLA_NOT_SUPPORTED.response()
        return when (command.ins) {
            INS_SELECT -> select(command).response()
            INS_READ_BINARY -> read(command)
            INS_UPDATE_BINARY -> StatusWord.COMMAND_NOT_ALLOWED.response()
            else -> StatusWord.INS_NOT_SUPPORTED.response()
        }
    }

    private fun select(command: CommandApdu): StatusWord {
        if (command.p1 != SELECT_BY_NAME && command.p1 != SELECT_BY_FILE_ID) return StatusWord.INCORRECT_P1_P2
        if (command.p2 != RETURN_FCI && command.p2 != RETURN_NOTHING) return StatusWord.INCORRECT_P1_P2
        if (command.data.isEmpty()) return StatusWord.WRONG_LENGTH
        return if (command.p1 == SELECT_BY_NAME) selectApplication(command.data) else selectFile(command.data)
    }

    private fun selectApplication(aid: ByteArray): StatusWord {
        reset()
        if (!aid.contentEquals(AID)) return StatusWord.FILE_NOT_FOUND
        sessionNdefFile = ndefFile()
        return StatusWord.OK
    }

    private fun selectFile(id: ByteArray): StatusWord {
        if (id.size != FILE_ID_SIZE) return StatusWord.WRONG_LENGTH
        val message = sessionNdefFile
        selected =
            when {
                message == null -> null
                id.contentEquals(CC_FILE_ID) -> CC_FILE
                id.contentEquals(NDEF_FILE_ID) -> message
                else -> null
            }
        val file = selected ?: return StatusWord.FILE_NOT_FOUND
        if (file === message && isWithdrawn()) {
            selected = null
            return StatusWord.COMMAND_NOT_ALLOWED
        }
        return StatusWord.OK
    }

    // Latched: after one refusal the reader has to select the application again.
    private fun isWithdrawn(): Boolean {
        if (!withdrawn) withdrawn = !ndefFile().contentEquals(sessionNdefFile)
        return withdrawn
    }

    private fun read(command: CommandApdu): ByteArray {
        val expected = command.expected
        if (expected == null || command.data.isNotEmpty()) return StatusWord.WRONG_LENGTH.response()
        val file = selected ?: return StatusWord.COMMAND_NOT_ALLOWED.response()
        if (file === sessionNdefFile && isWithdrawn()) return StatusWord.COMMAND_NOT_ALLOWED.response()
        val offset = (command.p1 shl 8) or command.p2
        if (offset >= file.size) return StatusWord.WRONG_OFFSET.response()
        // A short read ends with 9000: Android's reader treats any other status, warnings included, as failure.
        val length = minOf(expected, MAX_RESPONSE_DATA, file.size - offset)
        return StatusWord.OK.response(file.copyOfRange(offset, offset + length))
    }

    private companion object {
        const val CLA = 0x00
        const val INS_SELECT = 0xA4
        const val INS_READ_BINARY = 0xB0
        const val INS_UPDATE_BINARY = 0xD6
        const val SELECT_BY_FILE_ID = 0x00
        const val SELECT_BY_NAME = 0x04
        const val RETURN_FCI = 0x00
        const val RETURN_NOTHING = 0x0C
        const val FILE_ID_SIZE = 2

        // Declared as MLe and MLc. Android's reader never asks for more than 0xFF at once.
        const val MAX_RESPONSE_DATA = 0xFF
        const val MAX_COMMAND_DATA = 0xFF

        val AID = bytes(0xD2, 0x76, 0x00, 0x00, 0x85, 0x01, 0x01)
        val CC_FILE_ID = bytes(0xE1, 0x03)
        val NDEF_FILE_ID = bytes(0xE1, 0x04)

        val CC_FILE =
            bytes(0x00, 0x0F, 0x20) + // CCLEN, mapping version 2.0
                bytes(0x00, MAX_RESPONSE_DATA, 0x00, MAX_COMMAND_DATA) +
                bytes(0x04, 0x06) + NDEF_FILE_ID + // NDEF File Control TLV
                bytes(NdefFile.MAX_SIZE shr 8, NdefFile.MAX_SIZE and 0xFF) +
                bytes(0x00, 0xFF) // read granted, write denied

        fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }
    }
}
