package io.github.antik21.arrivals.sample

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.rpc.AddressKind
import io.github.antik21.arrivals.sample.logic.NodeChecks
import java.time.Instant

/** A node that says what a test tells it to; by default every address is a wallet and the clocks agree. */
internal class FakeNodes : NodeChecks {
    var answer: suspend (Address) -> AddressKind = { AddressKind.Wallet }
    var clock: suspend () -> Instant = { TestClock().instant() }
    var asked = 0

    override suspend fun kind(address: Address): AddressKind {
        asked++
        return answer(address)
    }

    override suspend fun time() = clock()
}
