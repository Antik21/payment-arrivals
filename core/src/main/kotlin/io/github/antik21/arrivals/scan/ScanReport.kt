package io.github.antik21.arrivals.scan

import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.rpc.RpcException

/**
 * The outcome of one scan.
 *
 * An order not listed in [incompleteOrders] was read at some moment of the scan, so it is known as of the start of
 * the scan at best. Listed are also orders with a stored, unfinalized transfer whose status or second read was not obtained.
 *
 * [transfers] is everything stored that counts as arrived. Pass [incompleteOrders] to the reconciler: nothing is known to be
 * unpaid for them. [disappeared] were seen before finality and stopped counting, so their orders move
 * back. It is a notice, not a record: a cancelled or crashed scan can write the change and never report it, and a
 * transfer can return later. Decide from [transfers].
 * [strayScanComplete] is false when transfers without a reference may be missing. [failures] explain both.
 */
public data class ScanReport(
    val transfers: List<ObservedTransfer>,
    val incompleteOrders: Set<String>,
    val disappeared: List<ObservedTransfer>,
    val strayScanComplete: Boolean,
    val failures: List<RpcException>,
)
