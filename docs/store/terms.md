# Terms of use: Payment Arrivals Sample

**Draft. Not reviewed by a lawyer.** Do not rely on it as legal advice.

Last updated: 2026-12-28

These terms cover the Android app **Payment Arrivals Sample** (`io.github.antik21.arrivals.sample`). By using the
app you accept them. If you do not accept them, do not use it. "We" means the developer of the app: `[contact]`.

## What the app is

A sample for the open-source library `payment-arrivals`. It shows how an app can create a Solana Pay payment
request, see what arrived and build a refund. It is meant for trying out and learning, mostly by developers.
It is not a point-of-sale or payment product. Its receipt is not a fiscal document.

## Devnet and test tokens only

The app works on Solana **devnet**, a public test network, with test tokens that have no value. It cannot
accept real money. Do not use it to charge for goods or services, and do not treat anything it shows as proof of
a real payment. Devnet and its tokens are outside our control: they can stop working, be reset or lose history.

## No custody, no keys

The app never holds funds and never asks for or stores private keys or recovery phrases. A refund is signed in
your own wallet app, which may also send it. Never type a private key or recovery phrase into this app.

## What you are responsible for

- Check the receiving address, and before signing a refund, the destination and the amount. A transaction that
  the network has accepted cannot be reversed by the app or by us.
- The status shown can be late, incomplete or wrong. "Could not check" does not mean "not paid", and finding
  nothing is not proof that nothing was sent.
- Payment requests and transactions can be seen by others, and devnet transactions are public. Do not put
  personal or confidential data in a note.

## No financial service or advice

The app is not a bank, exchange, payment service, money transmitter or wallet. It does not buy, sell, convert or
keep any asset for you. Nothing in it is financial, investment, tax or legal advice.

## Third parties

- **Public devnet node** (`https://api.devnet.solana.com`): run by someone else. The app sends it requests to
  read the chain and to send a signed refund. It may be slow, limit requests or be unavailable.
- **Your wallet app**, and any app you share or copy data to: you choose it, and its own terms apply.

We do not control these and are not responsible for what they do. What they receive is described in the
[privacy policy](../privacy-policy.md).

## Licence, warranty and liability

The source code is open under the [Apache License 2.0](../../LICENSE). These terms do not limit the rights that
licence gives you. Third-party components keep their own licences, listed on the app's About screen.

The app is provided **"as is", without warranties or conditions of any kind**, as set out in sections 7 and 8 of
the Apache License 2.0. As far as the law allows, we are not liable for any damage or loss from using it or from
being unable to use it. Nothing here removes rights that the law does not let you give up.

## Stopping

You can stop at any time: uninstall the app, or clear its storage in the Android settings. If you connected a
wallet, you can also remove the app from the wallet's list of connected apps, if your wallet has one. This does
not delete public devnet transactions or data held by others.

## Changes

We may change the app, stop offering it or change these terms. A new version of the terms is published with a new
date. Continuing to use the app after that means you accept it.

## Governing law

`[governing law]`

## Contact

`[contact]`
