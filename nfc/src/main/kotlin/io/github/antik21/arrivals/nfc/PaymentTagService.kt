package io.github.antik21.arrivals.nfc

import android.nfc.cardemulation.HostApduService
import android.os.Bundle

internal class PaymentTagService : HostApduService() {
    private val tag = Type4Tag { PublishedRequest.ndefFile }

    override fun processCommandApdu(
        commandApdu: ByteArray,
        extras: Bundle?,
    ): ByteArray = tag.process(commandApdu)

    override fun onDeactivated(reason: Int) {
        tag.reset()
    }
}
