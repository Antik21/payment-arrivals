# Privacy policy: Payment Arrivals Sample

Last updated: 2026-12-28

This policy covers the release build of the Android app **Payment Arrivals Sample**
(`io.github.antik21.arrivals.sample`). The app is a sample for the open-source library `payment-arrivals`.
It works on Solana **devnet** only, with test tokens that have no value.

## Summary

- The developer of the app runs no server for it and receives no data from it.
- The app has no accounts, no analytics, no advertising and no crash reporting of its own.
- It never asks for or holds private keys or recovery phrases.
- To do its job it sends requests to a public Solana devnet node, and it works with your wallet app.

## Stored on your device

In the app's private storage:

- your receiving address;
- your orders: amount, token, reference, order id, times and the optional note;
- transfers found for those addresses, including transaction signatures, amounts, times, the addresses involved
  and, when known, the payer's address;
- transfers that disappeared before they were final;
- refunds: destination address, amount, state, transaction signature and the signed transaction;
- how far each address history has been read.

Android may also keep what you typed into a form (amount, note, addresses) to restore the screen.
The app does not encrypt these files itself. It relies on Android's storage protection.

The wallet authorization token is kept in memory only and is gone when the app process ends.

## Sent over the network

The app connects to the public Solana devnet node at `https://api.devnet.solana.com`, over HTTPS.
The node is run by a third party, not by the developer of the app.

The node receives:

- your IP address and ordinary connection data, such as the HTTP client name and the time of each request;
- the addresses the app looks up: order references, your receiving token account, and, for a refund, the
  destination address and its token account;
- transaction signatures the app asks about;
- a signed refund transaction, when the app sends it. It includes the sender, destination, amount and a memo
  with the order id and the signature of the refunded transfer.

So the node operator can link your IP address to the addresses you look up. How long it keeps that is governed
by the operator's own policy.

Transactions on Solana, devnet included, are public. Anyone can see the addresses, amounts, references and
memos of payments and refunds. The app cannot delete them.

## Shared with other apps and people

- **Wallet app** (Mobile Wallet Adapter), when you connect a wallet or sign a refund. It receives the app's name,
  its project web address, the network (devnet) and the transaction to sign. The app receives the wallet's
  account address and the signed transaction or its signature. If the wallet only supports it, the wallet sends
  the transaction itself. The wallet's own policy applies to what it does.
- **The payer**, when you show a payment request by QR code or NFC. It contains your receiving address, the
  amount, the token, the order reference and your note. Anyone who can scan the screen, or bring a reader to the
  unlocked phone while the request is shown, can read it. Do not put personal data in the note.
- **Clipboard**, when you press a copy button. Other apps or your keyboard may be able to read it.
- **Share receipt**, only when you press it. The text goes to the app you choose. It contains the order id and
  amount, addresses, the note, transaction signatures and refund state.

## Permissions

| Permission | Why |
|---|---|
| `INTERNET` | to reach the devnet node |
| `NFC` | to offer a payment request as an NFC tag; the app works without NFC |
| `ACCESS_NETWORK_STATE` | to notice that the phone's internet connection returned and check again sooner; libraries the app uses (Mobile Wallet Adapter, OkHttp) declare it too |

The merged manifest also has an app-private permission added by AndroidX that guards the app's own broadcasts.
The app does not request the camera, location, contacts, storage or notifications.

## Backups and transfer to another device

Backup is turned off, and all app data is excluded from cloud backup and device-to-device transfer.

## Keeping and deleting data

Data stays on your device until you delete it. The app has no button to delete single orders.
To delete everything, use Android **Settings → Apps → Payment Arrivals Sample → Storage → Clear storage**, or
uninstall the app. Names of these menu items differ between devices.

This does not delete public transactions on devnet, records kept by the node operator or your wallet, or anything
you copied or shared.

## Changes

A change to what the app stores or sends will be written here with a new date.

## Contact

[contact]
