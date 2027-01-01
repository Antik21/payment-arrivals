package io.github.antik21.arrivals.testing

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.rpc.RpcClient
import io.github.antik21.arrivals.rpc.RpcTransport
import io.github.antik21.arrivals.scan.ScanStore
import io.github.antik21.arrivals.scan.Scanner
import kotlinx.coroutines.test.runTest
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

class FillScanStoreTest {
    @Test
    fun `a filled store reads back as the scanner's own`() =
        runTest {
            val entries = mutableMapOf<String, String>()
            val store =
                object : ScanStore {
                    override suspend fun read(): Map<String, String> = entries.toMap()

                    override suspend fun write(changes: Map<String, String?>) {
                        changes.forEach { (key, value) -> if (value == null) entries -= key else entries[key] = value }
                    }
                }
            val wallet = Address("FLUKaShMGJz2E3yy2kqqvQL3Sk1dWEVGRCa8fVRy93QX")
            val order = OrderFactory().create("a", wallet, Token.DEVNET_USDC, "4.50", Duration.ofMinutes(5))
            val arrived = observedTransfer(order)
            val vanished = observedTransfer(order)

            fillScanStore(store, listOf(arrived), listOf(vanished))
            val scanner = Scanner(RpcClient(Cluster.DEVNET, RpcTransport { error("no request") }), store)
            val stored = scanner.stored()

            assertEquals(listOf(arrived), stored.transfers)
            assertEquals(listOf(vanished), stored.disappeared)
        }
}
