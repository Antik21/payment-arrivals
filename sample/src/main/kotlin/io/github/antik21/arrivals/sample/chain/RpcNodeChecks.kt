package io.github.antik21.arrivals.sample.chain

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.sample.logic.NodeChecks

class RpcNodeChecks(
    private val rpc: RpcClient,
) : NodeChecks {
    override suspend fun kind(address: Address) = rpc.addressKind(address)

    override suspend fun time() = rpc.clusterTime()
}
