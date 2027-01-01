package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Signature

/** An order closed with [Scanner.close]: its [reference] and the transfers [counted] as settled then or since. */
public class ClosedOrder(
    public val reference: Address,
    counted: Set<Signature>,
) {
    public val counted: Set<Signature> = counted.toSet()

    override fun equals(other: Any?): Boolean =
        other is ClosedOrder && reference == other.reference && counted == other.counted

    override fun hashCode(): Int = listOf(reference, counted).hashCode()

    override fun toString(): String = "ClosedOrder(reference=$reference, counted=$counted)"
}
