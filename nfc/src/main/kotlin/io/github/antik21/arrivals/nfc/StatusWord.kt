package io.github.antik21.arrivals.nfc

/** ISO 7816-4 status words, as named in Java Card `ISO7816` and Android's `tags_defs.h`. */
internal enum class StatusWord(
    private val code: Int,
) {
    OK(0x9000),
    WRONG_LENGTH(0x6700),
    COMMAND_NOT_ALLOWED(0x6986),
    FILE_NOT_FOUND(0x6A82),
    INCORRECT_P1_P2(0x6A86),
    WRONG_OFFSET(0x6B00),
    INS_NOT_SUPPORTED(0x6D00),
    CLA_NOT_SUPPORTED(0x6E00),
    ;

    fun response(data: ByteArray = ByteArray(0)): ByteArray = data + byteArrayOf((code shr 8).toByte(), code.toByte())
}
