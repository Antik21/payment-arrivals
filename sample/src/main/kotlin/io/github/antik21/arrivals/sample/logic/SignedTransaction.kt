package io.github.antik21.arrivals.sample.logic

private const val SIGNATURE_BYTES = 64

/**
 * Whether [signed] is [built] with its single signature filled in and nothing else changed.
 * [built] must be a serialized transaction with one empty signature.
 */
fun isSignedCopy(
    built: ByteArray,
    signed: ByteArray,
): Boolean {
    val message = 1 + SIGNATURE_BYTES
    if (built.size <= message || signed.size != built.size) return false
    if (built[0].toInt() != 1 || signed[0].toInt() != 1) return false
    val unsigned = (1 until message).all { signed[it].toInt() == 0 }
    return !unsigned && (message until built.size).all { built[it] == signed[it] }
}
