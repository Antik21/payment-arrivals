package io.github.antik21.arrivals.nfc

/** Content of the NDEF file: a two-byte NLEN followed by the message. */
internal object NdefFile {
    /** Mapping version 2.0 addresses a file with 15 bits of offset. */
    const val MAX_SIZE = 0x7FFF

    private const val NLEN_SIZE = 2
    private const val SHORT_HEADER = 0xD1 // MB, ME, SR, TNF well-known
    private const val LONG_HEADER = 0xC1 // MB, ME, TNF well-known
    private const val URI_TYPE = 'U'.code
    private const val NO_PREFIX = 0
    private const val SCHEME = "solana:"

    val EMPTY: ByteArray get() = ByteArray(NLEN_SIZE)

    fun ofPaymentUri(uri: String): ByteArray {
        require(uri.startsWith(SCHEME, ignoreCase = true) && uri.length > SCHEME.length) { "Not a solana: URI" }
        require(uri.all { it in '!'..'~' }) { "A URI is printable ASCII; percent-encode other characters" }
        require(uri.length < MAX_SIZE) { "URI is too long for a tag" }

        val payload = byteArrayOf(NO_PREFIX.toByte()) + uri.encodeToByteArray()
        val header =
            if (payload.size <= 0xFF) {
                bytes(SHORT_HEADER, 1, payload.size, URI_TYPE)
            } else {
                bytes(LONG_HEADER, 1, 0, 0, payload.size shr 8, payload.size, URI_TYPE)
            }
        val length = header.size + payload.size
        require(length <= MAX_SIZE - NLEN_SIZE) { "URI is too long for a tag" }
        return bytes(length shr 8, length) + header + payload
    }

    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }
}
