package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Signature
import java.math.BigInteger

private const val SIGNATURE_BYTES = 64
private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"

/**
 * The signature of a signed legacy or version 0 transaction, which is its id on chain. Store it before sending:
 * it is then known even if the answer to the send is lost.
 *
 * @throws IllegalArgumentException when a required signature is missing, or the bytes are not such a transaction.
 */
public fun transactionSignature(signedTransaction: ByteArray): Signature {
    // A count of 128 or more cannot fit a packet; the byte is then the prefix of another transaction format.
    val count = signedTransaction.firstOrNull()?.toInt() ?: 0
    require(count > 0) { "Not a signed legacy or version 0 transaction" }
    require(signedTransaction.size > 1 + count * SIGNATURE_BYTES) { "Transaction is truncated" }
    val signatures =
        List(count) { signedTransaction.copyOfRange(1 + it * SIGNATURE_BYTES, 1 + (it + 1) * SIGNATURE_BYTES) }
    require(signatures.all { signature -> signature.any { it != 0.toByte() } }) { "Transaction is not signed" }
    return Signature.of(signatures.first())
}

private const val MAX_SIGNATURE_TEXT = 88

internal fun isSignature(text: String): Boolean {
    // The length first: decoding takes time in the square of it.
    if (text.length !in SIGNATURE_BYTES..MAX_SIGNATURE_TEXT || text.any { it !in ALPHABET }) return false
    val base = ALPHABET.length.toBigInteger()
    val value = text.fold(BigInteger.ZERO) { sum, char -> sum * base + ALPHABET.indexOf(char).toBigInteger() }
    val zeros = text.takeWhile { it == ALPHABET.first() }.length
    return zeros + (value.bitLength() + Byte.SIZE_BITS - 1) / Byte.SIZE_BITS == SIGNATURE_BYTES
}

// The SDK only encodes 32-byte keys on the compile classpath; a signature is twice that.
internal fun base58(bytes: ByteArray): String {
    val base = ALPHABET.length.toBigInteger()
    var value = BigInteger(1, bytes)
    val digits = StringBuilder()
    while (value.signum() > 0) {
        val (quotient, remainder) = value.divideAndRemainder(base)
        digits.append(ALPHABET[remainder.toInt()])
        value = quotient
    }
    repeat(bytes.takeWhile { it == 0.toByte() }.size) { digits.append(ALPHABET.first()) }
    return digits.reverse().toString()
}
