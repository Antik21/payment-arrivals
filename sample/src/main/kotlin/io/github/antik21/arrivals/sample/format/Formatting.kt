package io.github.antik21.arrivals.sample.format

/** `59:05`, or `1:02:03` from one hour up. Negative input reads as zero. */
fun formatTimeLeft(seconds: Long): String {
    val total = seconds.coerceAtLeast(0)
    val hours = total / 3600
    val minutes = total % 3600 / 60
    val rest = (total % 60).toString().padStart(2, '0')
    return if (hours > 0) {
        "$hours:${minutes.toString().padStart(2, '0')}:$rest"
    } else {
        "$minutes:$rest"
    }
}

/** Keeps both ends of an address or signature, the parts people compare. */
fun shortenKey(
    key: String,
    keep: Int = 6,
): String = if (key.length <= keep * 2 + 1) key else key.take(keep) + "…" + key.takeLast(keep)
