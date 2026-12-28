package io.github.antik21.arrivals.sample.logic

import java.text.BreakIterator

/** At most [max] UTF-16 units, cut between what a person sees as characters. */
fun String.cutWhole(max: Int): String {
    if (length <= max) return this
    val characters = BreakIterator.getCharacterInstance().also { it.setText(this) }
    val end = characters.preceding(max + 1)
    if (end > 0) return substring(0, end)
    // One character longer than the field: cut inside it, but never inside a code point.
    return substring(0, if (this[max - 1].isHighSurrogate()) max - 1 else max)
}
