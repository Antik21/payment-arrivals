package io.github.antik21.arrivals.sample

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import io.github.antik21.arrivals.sample.chain.DeviceNetwork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class DeviceNetworkTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val said = mutableListOf<Boolean>()

    private fun capabilities(working: Boolean): NetworkCapabilities =
        ShadowNetworkCapabilities.newInstance().also {
            if (working) shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }

    private fun listen(working: Boolean) {
        shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, capabilities(working))
        DeviceNetwork(context).changes().onEach { said += it }.launchIn(scope)
    }

    private fun expect(vararg words: Boolean) {
        assertEquals(words.toList(), said)
        said.clear()
    }

    // With no usable network the system may call nothing back: the first word would then be taken for how it stood.
    @Test
    fun saysAtOnceHowThingsStand() {
        listen(working = false)
        expect(false)
        scope.cancel()

        val again = CoroutineScope(Dispatchers.Unconfined)
        shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, capabilities(true))
        DeviceNetwork(context).changes().onEach { said += it }.launchIn(again)
        expect(true)
        again.cancel()
    }

    @Test
    fun saysWhenANetworkStartsWorkingAndWhenNoneDoes() {
        listen(working = true)
        expect(true)
        val callback = shadowOf(manager).networkCallbacks.single()
        val first = manager.activeNetwork!!
        val other = ShadowNetwork.newInstance(2)

        // The system repeats the network it already uses.
        repeat(2) { callback.onCapabilitiesChanged(first, capabilities(true)) }
        expect()
        callback.onLost(first)
        expect(false)
        callback.onCapabilitiesChanged(first, capabilities(false))
        expect()
        callback.onCapabilitiesChanged(first, capabilities(true))
        expect(true)
        // From one working network straight to another: nothing is ever lost.
        callback.onCapabilitiesChanged(other, capabilities(true))
        expect(true)
        callback.onLost(first)
        expect()
        callback.onCapabilitiesChanged(other, capabilities(false))
        expect(false)
        scope.cancel()

        assertEquals(0, shadowOf(manager).networkCallbacks.size)
    }
}
