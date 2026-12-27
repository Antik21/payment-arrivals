package io.github.antik21.arrivals.localnet

import io.github.antik21.arrivals.Address
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

// Written from the wire format, not with the SDK under test.
internal class Meta(
    val address: Address,
    val signer: Boolean = false,
    val writable: Boolean = false,
)

internal class Instruction(
    val program: Address,
    val accounts: List<Meta>,
    val data: ByteArray,
)

internal fun u64(value: Long): ByteArray =
    ByteBuffer
        .allocate(8)
        .order(ByteOrder.LITTLE_ENDIAN)
        .putLong(value)
        .array()

internal fun u32(value: Int): ByteArray =
    ByteBuffer
        .allocate(4)
        .order(ByteOrder.LITTLE_ENDIAN)
        .putInt(value)
        .array()

internal fun Address.bytes(): ByteArray = toPublicKey().bytes

/** Accounts in message order: the fee payer, then signers before the rest, writable before read-only. */
private class Accounts(
    feePayer: Address,
    instructions: List<Instruction>,
) {
    val keys: List<Address>
    val header: ByteArray

    init {
        val metas =
            listOf(Meta(feePayer, signer = true, writable = true)) +
                instructions.flatMap { it.accounts + Meta(it.program) }
        val merged =
            metas.groupBy { it.address }.map { (address, uses) ->
                Meta(address, uses.any { it.signer }, uses.any { it.writable })
            }
        val sorted = merged.sortedWith(compareBy({ !it.signer }, { !it.writable }))
        keys = sorted.map { it.address }
        header =
            byteArrayOf(
                sorted.count { it.signer }.toByte(),
                sorted.count { it.signer && !it.writable }.toByte(),
                sorted.count { !it.signer && !it.writable }.toByte(),
            )
    }
}

private fun ByteArrayOutputStream.compact(value: Int) {
    var rest = value
    while (rest >= 0x80) {
        write(rest and 0x7F or 0x80)
        rest = rest ushr 7
    }
    write(rest)
}

/** A signed legacy transaction. */
internal fun legacy(
    blockhash: Address,
    instructions: List<Instruction>,
    feePayer: Keypair,
    others: List<Keypair> = emptyList(),
): ByteArray {
    val accounts = Accounts(feePayer.address, instructions)
    val message = ByteArrayOutputStream()
    message.write(accounts.header)
    message.compact(accounts.keys.size)
    accounts.keys.forEach { message.write(it.bytes()) }
    message.write(blockhash.bytes())
    message.compact(instructions.size)
    instructions.forEach { instruction ->
        message.write(accounts.keys.indexOf(instruction.program))
        message.compact(instruction.accounts.size)
        instruction.accounts.forEach { message.write(accounts.keys.indexOf(it.address)) }
        message.compact(instruction.data.size)
        message.write(instruction.data)
    }
    val unsigned = ByteArrayOutputStream()
    unsigned.compact(accounts.header[0].toInt())
    repeat(accounts.header[0].toInt()) { unsigned.write(ByteArray(SIGNATURE)) }
    unsigned.write(message.toByteArray())
    return sign(unsigned.toByteArray(), listOf(feePayer) + others)
}

/** Fills the empty signatures of a serialized legacy transaction, as a wallet does with bytes it was handed. */
internal fun sign(
    transaction: ByteArray,
    signers: List<Keypair>,
): ByteArray {
    val count = transaction[0].toInt()
    val start = 1 + count * SIGNATURE
    val message = transaction.copyOfRange(start, transaction.size)
    check(message[0].toInt() == count) { "Signature count differs from the header" }
    val signed = transaction.copyOf()
    repeat(count) { index ->
        // Three header bytes and a one-byte account count precede the keys.
        val at = 4 + index * Address.SIZE
        val key = Address.of(message.copyOfRange(at, at + Address.SIZE))
        val signer = requireNotNull(signers.find { it.address == key }) { "No key for required signer $key" }
        signer.sign(message).copyInto(signed, 1 + index * SIGNATURE)
    }
    return signed
}

/** A signed version 1 transaction (SIMD-0385). Without config values its budgets would be zero. */
internal fun v1(
    blockhash: Address,
    instructions: List<Instruction>,
    feePayer: Keypair,
): ByteArray {
    val accounts = Accounts(feePayer.address, instructions)
    val message = ByteArrayOutputStream()
    message.write(V1_PREFIX)
    message.write(accounts.header)
    message.write(u32(V1_COMPUTE_AND_DATA_LIMITS))
    message.write(blockhash.bytes())
    message.write(instructions.size)
    message.write(accounts.keys.size)
    accounts.keys.forEach { message.write(it.bytes()) }
    message.write(u32(200_000))
    message.write(u32(1 shl 26))
    instructions.forEach { instruction ->
        message.write(accounts.keys.indexOf(instruction.program))
        message.write(instruction.accounts.size)
        message.write(instruction.data.size and 0xFF)
        message.write(instruction.data.size ushr 8)
    }
    instructions.forEach { instruction ->
        instruction.accounts.forEach { message.write(accounts.keys.indexOf(it.address)) }
        message.write(instruction.data)
    }
    val bytes = message.toByteArray()
    return bytes + feePayer.sign(bytes)
}

private const val SIGNATURE = 64
private const val V1_PREFIX = 0x81
private const val V1_COMPUTE_AND_DATA_LIMITS = 0b1100
