package io.github.antik21.arrivals

import io.github.antik21.arrivals.rpc.base58
import io.github.antik21.arrivals.rpc.isSignature

/**
 * A transaction signature, which is the transaction's id on chain: 64 bytes in base58.
 *
 * Construction throws [IllegalArgumentException] for anything else.
 */
@JvmInline
public value class Signature(
    public val base58: String,
) {
    init {
        // Without the input: what was pasted here by mistake may be a key.
        require(isSignature(base58)) { "Not a 64-byte base58 signature: ${base58.length} characters" }
    }

    override fun toString(): String = base58

    internal companion object {
        fun of(bytes: ByteArray): Signature = Signature(base58(bytes))
    }
}
