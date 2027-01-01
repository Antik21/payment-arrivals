package io.github.antik21.arrivals

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// 10.0.2.2 is how an Android emulator reaches its host.
private val THIS_COMPUTER = Regex("""localhost|.+\.localhost|127(\.[0-9]{1,3}){3}|::1|10\.0\.2\.2""")

/**
 * Plain http would let anyone on the way make an unpaid order look paid, so it is for this computer only.
 * The URL is left out of the message: it often carries an access key.
 */
internal fun requireEndpoint(url: String): String {
    val parsed = requireNotNull(url.toHttpUrlOrNull()) { "Not an http or https URL of a node" }
    require(parsed.isHttps || THIS_COMPUTER.matches(parsed.host)) {
        "Plain http is only for a node on this computer, use https for ${parsed.host}"
    }
    return url
}

/** Only where the node is: keys travel in the user info, the path or the query. */
internal fun redactedUrl(url: String): String {
    val parsed = url.toHttpUrlOrNull() ?: return "…"
    val origin =
        parsed
            .newBuilder()
            .username("")
            .password("")
            .encodedPath("/")
            .query(null)
            .fragment(null)
            .build()
    return if (origin == parsed) origin.toString() else "$origin…"
}
