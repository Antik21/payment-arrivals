package consumer.nfconly

import android.app.Activity
import android.os.Bundle
import io.github.antik21.arrivals.nfc.PaymentPublication
import io.github.antik21.arrivals.nfc.PaymentTag

class TagActivity : Activity() {
    private var publication: PaymentPublication? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "${PaymentTag.state(this)}"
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
