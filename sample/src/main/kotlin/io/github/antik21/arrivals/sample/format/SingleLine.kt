package io.github.antik21.arrivals.sample.format

private val BIDI_CONTROLS = setOf('\u061C', '\u200E', '\u200F') + ('\u202A'..'\u202E') + ('\u2066'..'\u2069')

/** For typed or foreign text in a plain-text document: it can neither add lines nor reorder them. */
fun singleLine(text: String): String =
    text
        .filterNot { it in BIDI_CONTROLS }
        .map { if (it.isISOControl() || it == '\u2028' || it == '\u2029') ' ' else it }
        .joinToString("")
