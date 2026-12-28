# Solana dApp Store listing (draft)

Not submitted. The app is a **devnet sample**: it moves test tokens only, which have no value.

## Name (limit 25 characters)

Payment Arrivals Sample

## Short description (limit 50 characters)

Devnet sample: see what Solana Pay really sent

## Long description (no documented limit)

This is a devnet sample app. It works with test tokens only. It cannot accept real money.

It shows what the open-source Kotlin library payment-arrivals does for an app that receives Solana Pay payments:

- Create a payment request and show it as a QR code or over NFC.
- See what really arrived: waiting, partly paid, paid, or could not check.
- See overpayments, second payments, late payments and wrong tokens.
- Refund a finalized payment. You sign in your own wallet.

The app never holds keys or funds. When it cannot read the history completely, it says so instead of saying
"not paid".

Before you start:

- Use a wallet set to devnet, with devnet USDC to pay and devnet SOL for fees.
- NFC needs an Android phone with host card emulation, and a payer wallet that opens Solana Pay from a tag.
  Not tested with real wallets yet. The QR code is the other way.
- This is not a point-of-sale product and its receipt is not a fiscal document.

## Category (suggestion)

Developer tools, if the portal offers it. Otherwise the closest utility category. Do not list it as a finance or
payment service: it is a sample. The official pages read for this draft give no list of categories, so check the
portal form.

## What's new (no documented limit)

First version, 0.1.0. A devnet sample: payment requests by QR code and NFC, arrival status, order history and
refunds of test tokens.

## Reviewer notes

The official pages read for this draft describe no field for reviewer notes. Use this text if the portal or
App Review asks.

> This is a devnet sample of an open-source library. It works on Solana devnet only, with test tokens. There is
> no mainnet option, no account and no login.
>
> To try it:
> 1. On the address screen, type any devnet wallet address you control, or connect a wallet.
> 2. Create a request, for example 1 USDC. The screen shows a QR code. A request expires in 15 minutes.
> 3. On a second device, pay it with a wallet set to devnet that supports Solana Pay, using devnet USDC.
>    The request screen offers no "copy link" button, so the payer has to scan the code or use NFC.
> 4. The status changes to paid. It may first show as not final, then final.
> 5. To refund: open the order details when the transfer is final, press Refund and sign with a Mobile Wallet
>    Adapter wallet that holds the receiving account and some devnet SOL.
>
> Without a payment you can still see request creation, the QR code, history and the About screen.
> The public devnet node is rate limited. The app may show "Could not check" and retry.
> The app has not been tested with real wallets yet.

## Required by the portal, still open

| Item | Value |
|---|---|
| App website (public) | `[website URL]` |
| Terms of use, public HTTPS page | `[terms URL]`, source: [`terms.md`](terms.md), a draft not reviewed by a lawyer |
| Privacy policy, public HTTPS page | `[privacy policy URL]`, source: [`privacy-policy.md`](../privacy-policy.md) |
| Support email | `[contact]` |
| Contact email | `[contact]` |
| Publisher wallet with some SOL | to be set up by the publisher |
| Release APK signed with a new key used only for this store | to be built; must support `arm64-v8a`, at most 2 GB |

## Assets

| Asset | Size and format | State |
|---|---|---|
| App icon | 512 × 512 px, with a background colour, no transparency | made: [`icon-512.png`](assets/icon-512.png), source [`icon.svg`](assets/icon.svg), same as the launcher icon. Alternative, not applied: [`icon-proposal.svg`](assets/icon-proposal.svg) |
| Banner | 1200 × 600 px | made: [`banner-1200x600.png`](assets/banner-1200x600.png), source [`banner.svg`](assets/banner.svg). Text is outlines of Roboto (SIL OFL 1.1) |
| Previews | 4 to 8 screenshots or videos. Screenshots: JPG, PNG, GIF or WebP, up to 3 MB each. Proposed: 5 PNG, 1080 × 1920 px (9:16), all the same size | still to be made |
| Video (optional) | MP4, up to 30 MB; 1920 × 1080 px strongly recommended. If it is not the first preview, it must match the first one's dimensions | still to be made |

Proposed screenshots, all with the "Devnet, test tokens only" banner visible: new request, request with QR code,
paid order details, history with an order that needs attention, refund form. Use test data only.

## Sources

Read on 2026-12-28:

- [Listing page guidelines](https://docs.solanamobile.com/dapp-store/listing-page-guidelines): name and short
  description limits, icon, banner, previews, video.
- [Submit a new app](https://docs.solanamobile.com/dapp-store/submit-new-app): APK, portal fields, links, review.
- [Build and sign an APK](https://docs.solanamobile.com/dapp-store/build-and-sign-an-apk): signing key.
- [Submit an update](https://docs.solanamobile.com/dapp-store/submit-an-update): "What's New".
- [Publisher policy](https://legal.solanamobile.com/publisher-policy-web): privacy disclosure; regulated
  financial services need documents.
