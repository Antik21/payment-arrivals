package io.github.antik21.arrivals

import java.math.BigInteger

private val TWO = BigInteger.valueOf(2)
private val P = TWO.pow(255) - BigInteger.valueOf(19)
private val D = (BigInteger.valueOf(-121665) * BigInteger.valueOf(121666).modInverse(P)).mod(P)

// Program-derived addresses are off the curve: no private key can ever spend from their token accounts.
internal fun Address.isOnCurve(): Boolean {
    val bytes = toPublicKey().bytes.reversedArray()
    val y = BigInteger(1, bytes).clearBit(255).mod(P)
    val u = (y * y - BigInteger.ONE).mod(P)
    val v = (D * y * y + BigInteger.ONE).mod(P)
    val x2 = u * v.modInverse(P) % P
    return x2.signum() == 0 || x2.modPow((P - BigInteger.ONE) / TWO, P) == BigInteger.ONE
}
