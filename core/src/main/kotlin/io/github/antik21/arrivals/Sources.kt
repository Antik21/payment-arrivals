package io.github.antik21.arrivals

import java.security.SecureRandom

/** Random bytes for payment references. */
public fun interface RandomSource {
    /** Exactly [size] bytes. Implementations used in production must be cryptographically secure. */
    public fun bytes(size: Int): ByteArray
}

/** [SecureRandom]; safe to share between threads. */
internal class SecureRandomSource : RandomSource {
    private val random = SecureRandom()

    override fun bytes(size: Int): ByteArray = ByteArray(size).also(random::nextBytes)
}
