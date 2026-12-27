package io.github.antik21.arrivals.localnet

import io.github.antik21.arrivals.Address
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature

/** A throwaway Ed25519 wallet that exists for one test run. */
internal class Keypair {
    private val privateKey: PrivateKey
    val address: Address

    init {
        val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        privateKey = pair.private
        // The X.509 encoding ends with the raw 32-byte key.
        address =
            Address.of(
                pair.public.encoded
                    .takeLast(Address.SIZE)
                    .toByteArray(),
            )
    }

    fun sign(message: ByteArray): ByteArray =
        Signature.getInstance("Ed25519").run {
            initSign(privateKey)
            update(message)
            sign()
        }
}
