package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Address
import java.time.Instant

private val CLOCK = Address("SysvarC1ock11111111111111111111111111111111")

/**
 * The chain's own clock, the Clock sysvar, to the second: the one block times are on. One request once the cluster
 * has been verified.
 *
 * It is the validators' estimate, not the real time: a stake-weighted median of their votes, allowed to drift from
 * the expected pace of an epoch. It can lag the real time, or run ahead, and a lagging node answers with an older
 * one still. Normally it is within seconds.
 *
 * @throws RpcException when the node cannot say or serves another cluster.
 */
public suspend fun RpcClient.clusterTime(): Instant {
    verifyCluster()
    val account = accountInfo(CLOCK) ?: malformed("no clock sysvar")
    val info = account.objectAt("data").objectAt("parsed").objectAt("info")
    val seconds = info.longAt("unixTimestamp")
    if (seconds !in 0..MAX_UNIX_SECONDS) malformed("unixTimestamp")
    return Instant.ofEpochSecond(seconds)
}
