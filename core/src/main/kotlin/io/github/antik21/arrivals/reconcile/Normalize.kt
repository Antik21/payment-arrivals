package io.github.antik21.arrivals.reconcile

import io.github.antik21.arrivals.detect.ObservedTransfer

internal val CHAIN_ORDER: Comparator<ObservedTransfer> =
    compareBy<ObservedTransfer>({ it.slot }, { it.position }, { it.signature.base58 }, { it.recipient.base58 })
        .thenBy { it.asset.toString() }

// Copies of one transfer are folded so that the result never depends on which copy came first.
internal fun normalize(transfers: List<ObservedTransfer>): List<ObservedTransfer> =
    transfers
        .groupBy { Triple(it.signature, it.recipient, it.asset) }
        .values
        .map { copies ->
            copies.reduce { a, b ->
                a.copy(
                    amount = if (b.amount.baseUnits < a.amount.baseUnits) b.amount else a.amount,
                    accountKeys = a.accountKeys + b.accountKeys,
                    payer = a.payer.takeIf { it == b.payer },
                    slot = minOf(a.slot, b.slot),
                    position = minOf(a.position, b.position),
                    blockTime = listOfNotNull(a.blockTime, b.blockTime).minOrNull(),
                    confirmation = maxOf(a.confirmation, b.confirmation),
                    foundVia = a.foundVia + b.foundVia,
                )
            }
        }.sortedWith(CHAIN_ORDER)
