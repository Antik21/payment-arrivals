package io.github.antik21.arrivals.refund

import io.github.antik21.arrivals.Address

internal class WireInstruction(
    val program: Address,
    val accounts: List<Address>,
    val data: List<Byte>,
)

/** A legacy transaction read by the wire format, independently of the SDK that wrote it. */
internal class WireTransaction(
    private val bytes: ByteArray,
) {
    private var at = 0
    val signatures: List<ByteArray> = List(length()) { take(64) }
    private val header = take(3)
    val accounts: List<Address> = List(length()) { Address.of(take(32)) }
    val blockhash: Address = Address.of(take(32))
    val instructions: List<WireInstruction> =
        List(length()) {
            val program = accounts[take(1)[0].toInt()]
            val used = take(length()).map { accounts[it.toInt()] }
            WireInstruction(program, used, take(length()).toList())
        }

    init {
        check(at == bytes.size && header[0].toInt() == signatures.size)
    }

    private fun take(count: Int): ByteArray = bytes.copyOfRange(at, at + count).also { at += count }

    private fun length(): Int {
        var value = 0
        var shift = 0
        while (true) {
            val byte = bytes[at++].toInt() and 0xFF
            value = value or ((byte and 0x7F) shl shift)
            if (byte < 0x80) return value
            shift += 7
        }
    }
}
