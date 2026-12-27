package io.github.antik21.arrivals.nfc

import android.content.Context
import android.content.pm.PackageManager
import android.nfc.NfcAdapter

/**
 * The NFC tag that hands a Solana Pay request to a payer's phone: a read-only NFC Forum Type 4 Tag
 * whose NDEF message is one URI record.
 *
 * There is one tag per process. It is empty until [publish], after the current publication is closed and
 * after process death. An external reader can read it while the screen is on and the device unlocked,
 * also with the application in the background, so close the publication when the request leaves the screen.
 */
public object PaymentTag {
    /**
     * Serves [uri] to readers that select the application from now on; a reader that selected a different
     * request is refused until it selects again. The last publication wins and replaces any earlier one.
     * Safe to call from any thread.
     *
     * @return the handle that takes this request off the tag.
     * @throws IllegalArgumentException if [uri] is not a `solana:` URI of printable ASCII,
     * or does not fit in a tag (about 32 700 bytes). The previous content then stays.
     */
    public fun publish(uri: String): PaymentPublication {
        val publication = PaymentPublication(NdefFile.ofPaymentUri(uri))
        PublishedRequest.replace(publication)
        return publication
    }

    /** Reads the current state of the device; nothing is cached. */
    public fun state(context: Context): NfcState =
        NfcState(
            isHceSupported = context.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION),
            isNfcEnabled = NfcAdapter.getDefaultAdapter(context)?.isEnabled == true,
        )
}
