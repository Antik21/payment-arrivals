package io.github.antik21.arrivals

import com.solana.publickey.SolanaPublicKey

/**
 * A 32-byte Solana address in base58: a wallet, a mint, a token account or a payment reference.
 *
 * Construction throws [IllegalArgumentException] for anything that does not decode to exactly 32 bytes.
 */
@JvmInline
public value class Address(
    public val base58: String,
) {
    init {
        val decoded = runCatching { SolanaPublicKey.from(base58) }.getOrNull()
        // Without the input: what was pasted here by mistake may be a key.
        require(decoded != null && decoded.bytes.size == SIZE && decoded.base58() == base58) {
            "Not a 32-byte base58 address: ${base58.length} characters"
        }
    }

    override fun toString(): String = base58

    internal fun toPublicKey(): SolanaPublicKey = SolanaPublicKey.from(base58)

    internal companion object {
        const val SIZE = 32

        fun of(bytes: ByteArray): Address = Address(SolanaPublicKey(bytes).base58())
    }
}
