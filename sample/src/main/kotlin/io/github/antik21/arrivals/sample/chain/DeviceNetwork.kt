package io.github.antik21.arrivals.sample.chain

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import io.github.antik21.arrivals.sample.logic.NetworkStatus
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow

/** The phone's default network, as far as the system has found that it reaches the internet. */
class DeviceNetwork(
    private val context: Context,
) : NetworkStatus {
    override fun changes(): Flow<Boolean> =
        callbackFlow {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            var working: Network? =
                manager.activeNetwork?.takeIf { manager.getNetworkCapabilities(it)?.validated() == true }

            fun now(network: Network?) {
                if (network == working) return
                working = network
                trySend(network != null)
            }
            val callback =
                object : ConnectivityManager.NetworkCallback() {
                    override fun onCapabilitiesChanged(
                        network: Network,
                        networkCapabilities: NetworkCapabilities,
                    ) = now(network.takeIf { networkCapabilities.validated() })

                    override fun onLost(network: Network) {
                        if (network == working) now(null)
                    }
                }
            // Said here: with no usable network the system may call nothing back.
            trySend(working != null)
            manager.registerDefaultNetworkCallback(callback)
            awaitClose { manager.unregisterNetworkCallback(callback) }
        }.buffer(Channel.UNLIMITED)

    private fun NetworkCapabilities.validated() = hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}
