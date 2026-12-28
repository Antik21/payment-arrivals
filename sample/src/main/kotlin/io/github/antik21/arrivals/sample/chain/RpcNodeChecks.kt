package io.github.antik21.arrivals.sample.chain

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.addressKind
import io.github.antik21.arrivals.rpc.clusterTime
import io.github.antik21.arrivals.sample.logic.NodeChecks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RpcNodeChecks(
    private val rpc: RpcClient,
) : NodeChecks {
    override suspend fun kind(address: Address) = withContext(Dispatchers.Default) { rpc.addressKind(address) }

    override suspend fun time() = rpc.clusterTime()
}
