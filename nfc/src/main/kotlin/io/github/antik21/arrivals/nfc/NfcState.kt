package io.github.antik21.arrivals.nfc

/**
 * What the device can do right now.
 *
 * @property isHceSupported the device declares host-based card emulation. Without it the tag never works.
 * @property isNfcEnabled NFC exists and is switched on. The user can change this at any time.
 */
public class NfcState(
    public val isHceSupported: Boolean,
    public val isNfcEnabled: Boolean,
) {
    /** Both of the above. It does not promise that a particular reader or wallet will open the request. */
    public val canEmulate: Boolean get() = isHceSupported && isNfcEnabled

    override fun equals(other: Any?): Boolean =
        other is NfcState && isHceSupported == other.isHceSupported && isNfcEnabled == other.isNfcEnabled

    override fun hashCode(): Int = 31 * isHceSupported.hashCode() + isNfcEnabled.hashCode()

    override fun toString(): String = "NfcState(isHceSupported=$isHceSupported, isNfcEnabled=$isNfcEnabled)"
}
