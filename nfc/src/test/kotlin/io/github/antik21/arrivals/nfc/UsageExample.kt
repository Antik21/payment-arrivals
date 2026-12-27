package io.github.antik21.arrivals.nfc

import android.app.Activity
import android.os.Bundle

/**
 * A receiver screen. The URI comes from wherever the application builds it,
 * for example `order.toTransferRequest().toUri()` of `:core`.
 */
internal class UsageExample : Activity() {
    private lateinit var requestUri: String
    private var publication: PaymentPublication? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestUri = checkNotNull(intent.getStringExtra("uri"))
    }

    override fun onResume() {
        super.onResume()
        // Published even with NFC off: the user can switch it on without this screen pausing.
        val published = PaymentTag.publish(requestUri)
        publication = published
        // Without the preference a tap may offer another app, or not work at all.
        if (!published.prefer(this)) title = "Scan the code"
    }

    override fun onPause() {
        publication?.close()
        publication = null
        super.onPause()
    }
}
