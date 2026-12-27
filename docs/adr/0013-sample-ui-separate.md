# 13. Sample UI is separate from the library

2026-12-27. Accepted.

Screens are stateless. They take their own immutable UI models with ready strings and report events as lambdas; they do not see `:core` types.
Parsing and formatting amounts stays in `:core`. The interface only writes a typed decimal comma as a point.

Everything about how the app looks lives in the `designsystem` package, so that the look can be replaced without touching behaviour.
Colours are fixed, not taken from the wallpaper: a status has to look the same on every device.

Rules the screens hold, whatever feeds them:

- One property decides both the QR code and NFC, so they cannot differ. A code always carries the amount it asks for.
- An order that could not be checked offers no code unless the receiver asks for it, and is never worded as unpaid.
- A final payment is celebrated only on the request screen that watched the order wait, never after returning to it.

Cost: the data layer maps library results to UI models, and a new order status or issue has to be added in both places.
It also has to pass the current status when a screen comes back, not a stale one, or the last rule is broken.

Navigation uses Navigation 3 with a back stack saved as strings.
