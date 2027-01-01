package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.Signature

/** The app keeps signatures as text, so that a damaged row stays a record and never stops the app. */
fun signatureOrNull(text: String): Signature? =
    try {
        Signature(text)
    } catch (_: IllegalArgumentException) {
        null
    }
