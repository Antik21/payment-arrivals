package io.github.antik21.arrivals.rpc

import io.github.antik21.arrivals.Address
import java.time.Instant

private val CLOCK = Address("SysvarC1ock11111111111111111111111111111111")

internal suspend fun RpcClient.chainTime(): Instant {
    verifyCluster()
    val account = accountInfo(CLOCK) ?: malformed("no clock sysvar")
    val info = account.objectAt("data").objectAt("parsed").objectAt("info")
    val seconds = info.longAt("unixTimestamp")
    if (seconds !in 0..MAX_UNIX_SECONDS) malformed("unixTimestamp")
    return Instant.ofEpochSecond(seconds)
}
