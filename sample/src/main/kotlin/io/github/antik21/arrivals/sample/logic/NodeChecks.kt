package io.github.antik21.arrivals.sample.logic

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.TimeSource
import io.github.antik21.arrivals.rpc.AddressKind
import io.github.antik21.arrivals.rpc.offlineAddressKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant

/** What is asked before an address or the phone's clock is trusted. */
interface NodeChecks {
    /** Throws when the node cannot say. */
    suspend fun kind(address: Address): AddressKind

    /** The clock block times are on. Throws when the node cannot say. */
    suspend fun time(): Instant
}

/** A phone further than this from the network's clock would expire requests at once or call payments late. */
val CLOCK_TOLERANCE: Duration = Duration.ofMinutes(5)

/** How long creating a request may wait for the node. A silent node stops nothing. */
val CHECK_WAIT: Duration = Duration.ofSeconds(2)

data class ClockOff(
    val phone: Instant,
    val network: Instant,
)

/** What stands against a new request. Null fields also when the node did not say in time. */
data class Objections(
    val address: AddressKind? = null,
    val clock: ClockOff? = null,
)

suspend fun NodeChecks.objections(
    recipient: Address,
    time: TimeSource,
): Objections {
    offlineAddressKind(recipient)?.let { return Objections(address = it) }
    return coroutineScope {
        val kind = async { inTime { kind(recipient) } }
        val clock =
            async {
                inTime { time() }?.let { network ->
                    val phone = time.now()
                    ClockOff(phone, network).takeIf { Duration.between(network, phone).abs() > CLOCK_TOLERANCE }
                }
            }
        Objections(kind.await()?.takeIf { it != AddressKind.Wallet }, clock.await())
    }
}

/** Null when the node cannot say. */
suspend fun <T : Any> answerOrNull(ask: suspend () -> T): T? =
    try {
        ask()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

private suspend fun <T : Any> inTime(ask: suspend () -> T): T? =
    withTimeoutOrNull(CHECK_WAIT.toMillis()) { answerOrNull(ask) }
