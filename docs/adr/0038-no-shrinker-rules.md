# 38. The libraries ship no R8 rules

2027-01-01. Accepted.

Neither `:nfc` (`consumer-rules`) nor `:core` (`META-INF/proguard`) carries rules of its own.

- The one class of `:nfc` that Android creates by name, `PaymentTagService`, is in its manifest, and the Android build
  generates the keep rule from there.
- The code of `:core` uses no reflection. Coroutines, serialization and OkHttp bring their own rules.

Checked by `consumer-check`: an Android application with full-mode R8 and no rules of its own keeps the service under
its name; on the JVM the main path gives the same result after full-mode R8 (the R8 version of that Android plugin),
with the library classes renamed.

On an API 36 emulator the release build of the `consumer-check` application gives "paid 4.5, closed, refund of 526
bytes" over a fake transport and over HTTP with `OkHttpRpcTransport`. The release build of `:sample` (also R8, with a
project dependency) worked with public devnet as far as "Waiting for payment".
