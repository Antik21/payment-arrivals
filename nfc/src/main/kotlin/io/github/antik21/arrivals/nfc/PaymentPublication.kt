package io.github.antik21.arrivals.nfc

import android.app.Activity
import android.content.ComponentName
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.nfc.cardemulation.CardEmulation
import java.lang.ref.WeakReference

/**
 * One request put on the tag by [PaymentTag.publish]. It is current until it is closed or another one is
 * published; a superseded publication never comes back, and closing or preferring it does nothing.
 */
public class PaymentPublication internal constructor(
    internal val ndefFile: ByteArray,
) : AutoCloseable {
    /**
     * Asks the system to route readers to this tag while [activity] is in the foreground, ahead of other
     * apps that emulate an NDEF tag. The preference belongs to the whole application and lasts until the
     * current publication is closed or the application leaves the foreground.
     *
     * Call on the main thread and only while [activity] is resumed: up to API 34 the platform throws
     * otherwise, newer versions may return false.
     *
     * @return false if this publication is not current, the device has no HCE or the system refused.
     * @throws IllegalArgumentException up to API 34, if [activity] is not resumed.
     */
    public fun prefer(activity: Activity): Boolean {
        val emulation = cardEmulation(activity) ?: return false
        val service = ComponentName(activity, PaymentTagService::class.java)
        val preferrer = WeakReference(activity)
        return PublishedRequest.prefer(
            publication = this,
            set = { emulation.setPreferredService(activity, service) },
            undo = { preferrer.get()?.let { unsetPreferred(emulation, it) } },
        )
    }

    /**
     * Empties the tag and drops the preference, if this publication is still current. Idempotent and never
     * throws. After [prefer], call on the main thread and preferably from `onPause`, while still resumed.
     */
    override fun close() {
        PublishedRequest.withdraw(this)
    }

    private fun unsetPreferred(
        emulation: CardEmulation,
        activity: Activity,
    ) {
        try {
            emulation.unsetPreferredService(activity)
        } catch (_: IllegalArgumentException) {
            // Not resumed: the system drops the preference itself once the application leaves the foreground.
        }
    }

    private fun cardEmulation(activity: Activity): CardEmulation? {
        // getInstance throws on a device without HCE.
        if (!activity.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)) return null
        return NfcAdapter.getDefaultAdapter(activity)?.let(CardEmulation::getInstance)
    }
}
