package io.github.antik21.arrivals.detect

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.FakeTransaction
import io.github.antik21.arrivals.MERCHANT
import io.github.antik21.arrivals.MERCHANT_ATA
import io.github.antik21.arrivals.OTHER_MINT
import io.github.antik21.arrivals.PAYER
import io.github.antik21.arrivals.PAYER_ATA
import io.github.antik21.arrivals.Row
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.USDC
import io.github.antik21.arrivals.fixtureTransaction
import io.github.antik21.arrivals.payment
import io.github.antik21.arrivals.reference
import io.github.antik21.arrivals.rpc.RpcException
import io.github.antik21.arrivals.sig
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private val MAIN = Asset.SplToken(USDC.mint, associated = true)

class TransferDetectorTest {
    private suspend fun detect(
        json: JsonObject,
        recipient: Address = MERCHANT,
    ): List<ObservedTransfer> {
        val signature =
            json
                .getValue("transaction")
                .jsonObject
                .getValue("signatures")
                .jsonArray[0]
                .jsonPrimitive.content
        val listing = Listing(signature, 0, Confirmation.Confirmed, recipient)
        return detectTransfers(json, listing, setOf(recipient))
    }

    private suspend fun detect(transaction: FakeTransaction) = detect(transaction.json())

    @Test
    fun `reads a devnet transfer whose fee another wallet paid, so has no payer`() =
        runTest {
            val found = detect(fixtureTransaction("transfer-create-idempotent.json")).single()

            assertEquals(MAIN, found.asset)
            assertEquals(TokenAmount(1_000_000uL, 6), found.amount)
            assertEquals(null, found.payer)
            assertEquals(537695234L, found.slot)
        }

    @Test
    fun `counts a missing pre balance as zero`() =
        runTest {
            val recipient = Address("F8VKHbY6A8bsqGiTiPpatKFvSLe4f5ZNHDDDK7HVbSHb")

            val found = detect(fixtureTransaction("transfer-new-account.json"), recipient).single()

            assertEquals(MAIN, found.asset)
            assertEquals(20_000uL, found.amount.baseUnits)
            assertEquals(Address("BkNxwuUkYU6Vpic8RNkEcGH9Y5qePui6aye2VzpDphUJ"), found.payer)
        }

    @Test
    fun `reads a devnet transaction with lookup table accounts`() =
        runTest {
            val recipient = Address("FE1WAmCroDuNA9uKRYWpsVXqa6rd4iWUTFwiZt2h1ec9")

            val found = detect(fixtureTransaction("transfer-lookup-tables.json"), recipient).single()

            assertEquals(805_042uL, found.amount.baseUnits)
            assertTrue(USDC.mint in found.accountKeys)
            assertEquals(20, found.accountKeys.size)
        }

    @Test
    fun `ignores a failed transaction`() =
        runTest {
            assertEquals(emptyList(), detect(payment("a", 10, failed = true)))
        }

    @Test
    fun `an account of another owner or mint does not count as the payment`() =
        runTest {
            val elsewhere = reference(40)
            val toStranger = FakeTransaction("a", listOf(Row(MERCHANT_ATA, PAYER, "0", "9")))
            val auxiliary = FakeTransaction("b", listOf(Row(elsewhere, MERCHANT, "0", "9")))
            val otherMint = FakeTransaction("c", listOf(Row(MERCHANT_ATA, MERCHANT, "0", "9", mint = OTHER_MINT)))

            assertEquals(emptyList(), detect(toStranger))
            assertEquals(Asset.SplToken(USDC.mint, associated = false), detect(auxiliary).single().asset)
            assertEquals(Asset.SplToken(OTHER_MINT, associated = false), detect(otherMint).single().asset)
        }

    @Test
    fun `reports SOL that arrived`() =
        runTest {
            val found = detect(FakeTransaction("a", lamports = mapOf(MERCHANT to (5L to 1_005L)))).single()

            assertEquals(Asset.Sol, found.asset)
            assertEquals(TokenAmount(1_000uL, 9), found.amount)
            assertEquals(null, found.payer)
        }

    @Test
    fun `money moved between the recipient's own accounts did not arrive`() =
        runTest {
            val own = reference(40)
            val shuffle =
                FakeTransaction(
                    "a",
                    listOf(Row(own, MERCHANT, "500", "0"), Row(MERCHANT_ATA, MERCHANT, "0", "500")),
                )

            assertEquals(emptyList(), detect(shuffle))
        }

    @Test
    fun `reads u64 balances exactly`() =
        runTest {
            val huge =
                FakeTransaction(
                    "a",
                    listOf(Row(MERCHANT_ATA, MERCHANT, "0", ULong.MAX_VALUE.toString())),
                )

            assertEquals(ULong.MAX_VALUE, detect(huge).single().amount.baseUnits)
        }

    private suspend fun payer(
        rows: List<Row>,
        signers: Set<Address> = setOf(PAYER),
    ): Address? = detect(FakeTransaction("a", rows, signers = signers)).single().payer

    private val toMerchant = Row(MERCHANT_ATA, MERCHANT, "0", "10")
    private val fromPayer = Row(PAYER_ATA, PAYER, "10", "0")

    @Test
    fun `the payer is the debited owner who alone signed`() =
        runTest {
            val second = Row(reference(41), PAYER, "5", "0")

            assertEquals(PAYER, payer(listOf(fromPayer, toMerchant)))
            assertEquals(PAYER, payer(listOf(fromPayer, second, Row(MERCHANT_ATA, MERCHANT, "0", "15"))))
        }

    @Test
    fun `no payer is guessed`() =
        runTest {
            val sponsor = reference(60)
            val pool = reference(61)
            val rows = listOf(fromPayer, toMerchant)

            assertEquals(null, payer(rows, signers = setOf(sponsor, PAYER)), "sponsored fee")
            assertEquals(null, payer(rows, signers = setOf(sponsor)), "owner did not sign")
            assertEquals(null, payer(listOf(Row(PAYER_ATA, pool, "10", "0"), toMerchant)), "swap pool")
            assertEquals(null, payer(rows + Row(reference(41), pool, "10", "0")), "two owners")
            assertEquals(null, payer(listOf(Row(PAYER_ATA, null, "10", "0"), toMerchant)), "unknown owner")
            assertEquals(null, payer(listOf(Row(PAYER_ATA, PAYER, "10", null), toMerchant)), "account closed")
        }

    @Test
    fun `no payer when the debited account changes owner`() =
        runTest {
            val json =
                FakeTransaction("a", listOf(fromPayer, toMerchant)).json().toString()
            val marker = "\"owner\":\"$PAYER\""
            val at = json.indexOf(marker, json.indexOf("postTokenBalances"))
            val changed = json.replaceRange(at, at + marker.length, "\"owner\":\"${reference(61)}\"")

            assertEquals(null, detect(Json.parseToJsonElement(changed).jsonObject).single().payer)
        }

    @Test
    fun `reads a devnet version 1 transaction`() =
        runTest {
            val recipient = Address("AVm1wwtnLtsdJSpgz8S2SfC4JDepipEwBpLYuHgQ25Yb")

            val found = detect(fixtureTransaction("transaction-v1.json"), recipient).single()

            assertEquals(Asset.Sol, found.asset)
            assertEquals(8_002_998uL, found.amount.baseUnits)
        }

    @Test
    fun `an absurd block time is malformed`() =
        runTest {
            listOf(-1L, Long.MAX_VALUE).forEach {
                assertFailsWith<RpcException.Malformed> { detect(payment("a", 10, blockTime = it)) }
            }
        }

    @Test
    fun `checks the signature even of a failed transaction`() =
        runTest {
            val listing = Listing("asked", 0, Confirmation.Confirmed, MERCHANT)

            assertFailsWith<RpcException.Malformed> {
                detectTransfers(payment("other", 10, failed = true).json(), listing, setOf(MERCHANT))
            }
        }

    @Test
    fun `a node answering with another transaction is rejected`() =
        runTest {
            val listing = Listing("asked", 0, Confirmation.Confirmed, MERCHANT)

            assertFailsWith<RpcException.Malformed> {
                detectTransfers(payment("other", 10).json(), listing, setOf(MERCHANT))
            }
        }

    @Test
    fun `unreadable data throws instead of reading as nothing`() =
        runTest {
            val good = payment("a", 10).json()
            val overflowing = FakeTransaction("a", listOf(Row(MERCHANT_ATA, MERCHANT, "0", "18446744073709551616")))
            val meta = good.getValue("meta").jsonObject
            val broken =
                listOf("err", "preTokenBalances", "postTokenBalances", "preBalances").map {
                    JsonObject(good + ("meta" to JsonObject(meta - it)))
                } + JsonObject(good - "meta") + overflowing.json()

            broken.forEach { assertFailsWith<RpcException.Malformed> { detect(it) } }
        }

    @Test
    fun `own funds are told by who owned the account before`() =
        runTest {
            val given = reference(40)
            val rows = listOf(Row(given, MERCHANT, "500", "0"), Row(MERCHANT_ATA, MERCHANT, "0", "500"))
            val json = FakeTransaction("a", rows).json().toString()
            // After the transaction the emptied account belongs to someone else.
            val marker = "\"owner\":\"$MERCHANT\""
            val at = json.indexOf(marker, json.indexOf("postTokenBalances"))
            val changed = json.replaceRange(at, at + marker.length, "\"owner\":\"${reference(61)}\"")
            val listing = Listing(sig("a").base58, 0, Confirmation.Finalized, MERCHANT)

            val transfers = detectTransfers(Json.parseToJsonElement(changed).jsonObject, listing, setOf(MERCHANT))

            assertEquals(emptyList(), transfers)
        }

    @Test
    fun `own funds come off the account that can pay an order first`() =
        runTest {
            val aux = reference(40)
            val rows =
                listOf(
                    Row(reference(41), MERCHANT, "500", "0"),
                    Row(MERCHANT_ATA, MERCHANT, "0", "500"),
                    Row(aux, MERCHANT, "0", "500"),
                    Row(PAYER_ATA, PAYER, "500", "0"),
                )
            val listing = Listing(sig("a").base58, 0, Confirmation.Finalized, MERCHANT)

            val transfers = detectTransfers(FakeTransaction("a", rows).json(), listing, setOf(MERCHANT))

            assertEquals(listOf(Asset.SplToken(USDC.mint, associated = false)), transfers.map { it.asset })
        }
}
