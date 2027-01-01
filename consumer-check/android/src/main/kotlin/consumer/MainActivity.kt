package consumer.app

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import consumer.runScenario
import io.github.antik21.arrivals.nfc.PaymentPublication
import io.github.antik21.arrivals.nfc.PaymentTag
import io.github.antik21.arrivals.rpc.OkHttpRpcTransport
import kotlinx.coroutines.runBlocking
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private var publication: PaymentPublication? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = TextView(this)
        setContentView(text)
        // A node of `:jvm:run --args="serve <port>"`: then the library's own HTTP transport is used.
        val rpcUrl = intent.getStringExtra("rpcUrl")
        thread {
            val outcome =
                runCatching {
                    runBlocking {
                        val inMemory = "in memory: ${runScenario()}"
                        if (rpcUrl == null) return@runBlocking inMemory
                        "$inMemory\nover HTTP: ${runScenario { OkHttpRpcTransport("$rpcUrl/?${it.query}") }}"
                    }
                }.getOrElse { "failed: $it" }
            Log.i("consumer-check", outcome)
            runOnUiThread { text.text = "$outcome\n${PaymentTag.state(this)}" }
        }
    }

    override fun onResume() {
        super.onResume()
        publication = PaymentTag.publish("solana:FLUKaShMGJz2E3yy2kqqvQL3Sk1dWEVGRCa8fVRy93QX").also { it.prefer(this) }
    }

    override fun onPause() {
        publication?.close()
        publication = null
        super.onPause()
    }
}
