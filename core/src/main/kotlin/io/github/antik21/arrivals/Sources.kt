package io.github.antik21.arrivals

import java.security.SecureRandom
import java.time.Instant

/** The current time. Replace it to control order creation in tests. */
public fun interface TimeSource {
    /** Wall-clock time; called on the caller's thread. */
    public fun now(): Instant
}

/** Random bytes for payment references. */
public fun interface RandomSource {
    /** Exactly [size] bytes. Implementations used in production must be cryptographically secure. */
    public fun bytes(size: Int): ByteArray
}

/** The device clock. */
public object SystemTimeSource : TimeSource {
    override fun now(): Instant = Instant.now()
}

/** [SecureRandom]; safe to share between threads. */
public class SecureRandomSource : RandomSource {
    private val random = SecureRandom()

    override fun bytes(size: Int): ByteArray = ByteArray(size).also(random::nextBytes)
}
