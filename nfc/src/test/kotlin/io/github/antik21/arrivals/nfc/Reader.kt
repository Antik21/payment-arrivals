package io.github.antik21.arrivals.nfc

/** The commands a Type 4 Tag reader sends. */
internal object Commands {
    val selectApplication = hex("00A4040007D276000085010100")
    val selectCc = hex("00A4000C02E103")
    val selectNdef = hex("00A4000C02E104")

    fun read(
        offset: Int,
        length: Int,
    ): ByteArray = byteArrayOf(0, 0xB0.toByte(), (offset shr 8).toByte(), offset.toByte(), length.toByte())
}

internal fun hex(text: String): ByteArray = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

internal fun ByteArray.hex(): String = joinToString("") { "%02X".format(it) }

internal fun ByteArray.status(): String = copyOfRange(size - 2, size).hex()

internal fun ByteArray.body(): ByteArray = copyOfRange(0, size - 2)

internal fun ByteArray.bigEndian(): Int = fold(0) { total, byte -> total * 256 + (byte.toInt() and 0xFF) }

internal fun Type4Tag.send(command: ByteArray): ByteArray {
    val response = process(command)
    check(response.status() == "9000") { "${command.hex()} -> ${response.status()}" }
    return response.body()
}

/** Reads the whole NDEF message of the already selected file, [chunk] bytes at a time. */
internal fun Type4Tag.readSelectedMessage(chunk: Int = 0xFF): ByteArray {
    val length = send(Commands.read(0, 2)).bigEndian()
    var message = ByteArray(0)
    while (message.size < length) {
        message += send(Commands.read(2 + message.size, minOf(chunk, length - message.size)))
    }
    return message
}

internal fun Type4Tag.readMessage(chunk: Int = 0xFF): ByteArray {
    send(Commands.selectApplication)
    send(Commands.selectNdef)
    return readSelectedMessage(chunk)
}

internal fun uriOfLength(length: Int): String = "solana:" + "a".repeat(length - "solana:".length)
