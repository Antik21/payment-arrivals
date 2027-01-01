package io.github.antik21.arrivals.testing

import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.detect.ObservedTransfer
import io.github.antik21.arrivals.scan.InternalStoreApi
import io.github.antik21.arrivals.scan.ScanStore
import io.github.antik21.arrivals.scan.storeEntries

/**
 * Writes into [store] what scans of [cluster] would have stored, for a test of an application: `Scanner.stored()`
 * then returns [transfers] and [disappeared] (see [observedTransfer]). Completeness is not stored, so no order is
 * complete: build a `ScanReport` for that, or scan against a node.
 */
@OptIn(InternalStoreApi::class)
public suspend fun fillScanStore(
    store: ScanStore,
    transfers: List<ObservedTransfer>,
    disappeared: List<ObservedTransfer> = emptyList(),
    cluster: Cluster = Cluster.DEVNET,
) {
    store.write(storeEntries(cluster, transfers, disappeared))
}
