package io.github.antik21.arrivals.localnet

import io.github.antik21.arrivals.associatedTokenAddress
import io.github.antik21.arrivals.rpc.AddressKind
import io.github.antik21.arrivals.rpc.addressKind
import io.github.antik21.arrivals.rpc.clusterTime
import kotlinx.coroutines.runBlocking
import org.junit.ClassRule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AddressScenarioTest {
    private val rpc by lazy { network.node.client() }

    @Test
    fun `tells a wallet from everything that only looks like an address`(): Unit =
        runBlocking {
            val shop = network.wallet().address
            network.fund(shop, network.usdc, 0)
            val tokenAccount = associatedTokenAddress(shop, network.usdc.mint)
            val keyed = Keypair()
            network.send(
                Ix
                    .createPlainTokenAccount(
                        shopPayer.address,
                        keyed.address,
                        shop,
                        network.usdc.mint,
                        network.rent(165),
                    ),
                shopPayer,
                listOf(keyed),
            )

            assertEquals(AddressKind.Wallet, rpc.addressKind(shop))
            assertEquals(AddressKind.Wallet, rpc.addressKind(Keypair().address))
            assertEquals(AddressKind.TokenAccount, rpc.addressKind(tokenAccount))
            assertEquals(AddressKind.TokenAccount, rpc.addressKind(keyed.address))
            assertEquals(AddressKind.Other, rpc.addressKind(associatedTokenAddress(shop, network.other.mint)))
            assertEquals(AddressKind.Mint, rpc.addressKind(network.usdc.mint))
        }

    @Test
    fun `reads the clock that block times come from`(): Unit =
        runBlocking {
            val before = Instant.now()

            val time = rpc.clusterTime()

            val off = Duration.between(before, time).abs()
            assertTrue(off < Duration.ofMinutes(1), "cluster $time, machine $before")
        }

    private val shopPayer by lazy { network.wallet() }

    private companion object {
        @ClassRule
        @JvmField
        val network = LocalNetwork()
    }
}
