package io.github.antik21.arrivals.sample

import android.content.Intent
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class EndpointChoiceTest {
    private fun chosen(url: String) =
        endpointFrom(
            Intent()
                .putExtra("rpcUrl", url)
                .putExtra("genesisHash", "cGfHiC6Kgg3FpFZvgwGcswsCRtp4aBP2fzuXRQPizuN")
                .putExtra("mint", "US517G5965aydkZ46HS38QLi7UQiSojurfbQfKCELFx"),
        )

    @Test
    fun fallbacksAreLocalToo() {
        val intent =
            Intent()
                .putExtra("rpcUrl", "http://10.0.2.2:8899")
                .putExtra("genesisHash", "cGfHiC6Kgg3FpFZvgwGcswsCRtp4aBP2fzuXRQPizuN")
                .putExtra("mint", "US517G5965aydkZ46HS38QLi7UQiSojurfbQfKCELFx")
                .putExtra("fallbackUrls", "http://10.0.2.2:8900,https://api.mainnet-beta.solana.com")

        assertEquals(listOf("http://10.0.2.2:8900"), endpointFrom(intent).fallbacks)
    }

    @Test
    fun onlyThisComputerCanReplaceDevnet() {
        for (url in listOf("http://10.0.2.2:8899", "http://127.0.0.1:8899", "http://localhost/")) {
            assertEquals(url, chosen(url).cluster.rpcUrl)
        }
        val foreign =
            listOf(
                "https://api.mainnet-beta.solana.com",
                "http://10.0.2.2.example.com:8899",
                "http://127.0.0.1@example.com/",
                "http://localhost:8899/../x",
                "http://192.168.1.10:8899",
            )
        for (url in foreign) {
            assertEquals(Endpoint.DEVNET, chosen(url), url)
        }
        assertEquals(Endpoint.DEVNET, endpointFrom(Intent().putExtra("rpcUrl", "http://10.0.2.2:8899")))
    }
}
