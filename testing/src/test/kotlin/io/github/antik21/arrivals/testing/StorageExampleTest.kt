package io.github.antik21.arrivals.testing

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.detect.Confirmation
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

class StorageExampleTest {
    private fun sampleOrder() =
        OrderFactory().create(
            id = "coffee-42",
            recipient = Address("FLUKaShMGJz2E3yy2kqqvQL3Sk1dWEVGRCa8fVRy93QX"),
            token = Token.DEVNET_USDC,
            amount = "4.50",
            validFor = Duration.ofMinutes(5),
            label = "Corner cafe",
        )

    @Test
    fun `the file store keeps the contract`() = runTest { checkTheStore(Files.createTempDirectory("store").toFile()) }

    @Test
    fun `what was saved of an order and a transfer comes back whole`() {
        val order = sampleOrder()
        val transfer = observedTransfer(order, confirmation = Confirmation.Finalized)

        assertEquals(order, restoreOrder(save(order)))
        assertEquals(transfer, restoreTransfer(save(transfer)))
    }

    @Test
    fun `the storage page shows the compiled example`() {
        val page = File("../docs/storage.md").readText()
        val shown = page.split("\n```kotlin\n").drop(1).map { it.substringBefore("\n```\n") }
        val compiled =
            listOf("StorageExample.kt", "StorageCheckExample.kt")
                .map { File("src/test/kotlin/io/github/antik21/arrivals/testing/$it").readText().trimEnd() }

        assertEquals(compiled, shown)
    }
}
