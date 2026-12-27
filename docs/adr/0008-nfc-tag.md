# 8. The NFC tag is a read-only Type 4 Tag that depends on nothing

2026-12-27. Accepted.

`:nfc` takes the request as a plain URI string and does not depend on `:core`, which would bring OkHttp,
coroutines and the Solana SDK for one call to `toUri()`. It accepts only `solana:` URIs of printable ASCII.

**Protocol.** Mapping version 2.0, AID `D2760000850101`, CC file `E103`, NDEF file `E104`, maximum file `0x7FFF`,
MLe = MLc = `0x00FF`, read access `00`, write access `FF`. Short APDUs only. The NFC Forum specification was not
consulted; values and behaviour follow what Android's own reader and tag code accept and return:

- [tags_defs.h](https://android.googlesource.com/platform/external/libnfc-nci/+/master/src/nfc/include/tags_defs.h): identifiers, CC layout, status words
- [rw_t4t.cc](https://android.googlesource.com/platform/system/nfc/+/5dc0d849340ee15f08687feb4b307190bf5fb3a0/src/nfc/tags/rw_t4t.cc): CC limits a reader enforces, anything but `9000` is a failure
- [ce_t4t.c](https://android.googlesource.com/platform/system/nfc/+/736a7974bf4d7811f5983e588cb2d42588d09afb/src/nfc/tags/ce_t4t.c): status words of a tag
- [Java Card ISO7816](https://docs.oracle.com/en/java/javacard/3.2/jcapi/api_classic/javacard/framework/ISO7816.html): `6A86`
- [NdefRecord.java](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-14.0.0_r1/core/java/android/nfc/NdefRecord.java): record flags, long form from 256 bytes of payload, no URI prefix code for `solana:`

**Sessions.** The message is taken when the reader selects the application. Once the published content differs
from it (compared by bytes, so publishing the same URI again changes nothing), READ BINARY of the NDEF file and
a new SELECT of it answer `6986` until the reader selects the application again. So a withdrawn request is not
handed out, and old and new bytes never mix. The message is not taken at the NDEF file SELECT, where a
re-SELECT would join the old length with new bytes. The cost: an interrupted reader has to start over.

**Ownership.** `publish` returns a handle, and only the current one can empty the tag, so a screen that closes
late cannot remove its successor's request. There is no global clear, and an earlier publication never returns:
closing the newest leaves the tag empty. Preferring is part of the handle because the platform keeps one
preference per application (by UID): a separate release call from one screen would drop another's
([PreferredServices.java](https://android.googlesource.com/platform/packages/apps/Nfc/+/refs/tags/android-14.0.0_r1/src/com/android/nfc/cardemulation/PreferredServices.java)).
The system drops it too when the application leaves the foreground.

**Security** ([HCE guide](https://developer.android.com/develop/connectivity/nfc/hce)).

- The service is exported because the system binds it; `BIND_NFC_SERVICE` keeps other apps out.
- `requireDeviceUnlock` is true: a receiver showing a request has the phone unlocked, and a locked phone
  left with a stale request must not serve it.
- The category is `other`, so the app never competes for the payment or wallet role.
- The request lives in memory only: after process death the tag is empty.

**Limits.**

- An external reader can read the tag while the application is in the background, until the publication is
  closed, provided the screen is on and the device unlocked.
- The NDEF AID is registered all the time, also when no request is shown: with another NDEF-emulating app
  installed, the system may show a chooser. Not verified on a device. The component is not toggled for it.
- The service must run in the same process as the publisher, which is the default.
