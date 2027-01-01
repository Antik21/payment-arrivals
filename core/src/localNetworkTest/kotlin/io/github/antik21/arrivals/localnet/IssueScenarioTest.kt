package io.github.antik21.arrivals.localnet

import io.github.antik21.arrivals.Address
import io.github.antik21.arrivals.Signature
import io.github.antik21.arrivals.TokenAmount
import io.github.antik21.arrivals.associatedTokenAddress
import io.github.antik21.arrivals.detect.Asset
import io.github.antik21.arrivals.detect.Confirmation
import io.github.antik21.arrivals.reconcile.Issue
import io.github.antik21.arrivals.reconcile.OrderStatus
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.ClassRule
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

private val PAID = OrderStatus.Paid(Confirmation.Finalized)

// Positions in the accounts of TransferChecked.
private const val SOURCE = 0
private const val DESTINATION = 2

/** Everything that can be wrong with what arrived. */
class IssueScenarioTest {
    @Test
    fun `partial, over, duplicate and late payments each show their own state`(): Unit =
        runBlocking {
            val shop = Shop(network).open()
            val payer = payer()
            val partial = shop.order("partial", "10")
            val over = shop.order("over", "10")
            val twice = shop.order("twice", "3")
            val late = shop.order("late", "2", Instant.now().minusSeconds(3600), Duration.ofMinutes(10))
            val unpaid = shop.order("unpaid", "1", Instant.now().minusSeconds(3600), Duration.ofMinutes(10))

            shop.pay(partial, payer, "4")
            val tooMuch = shop.pay(over, payer, "12.000001")
            shop.pay(twice, payer)
            val again = shop.pay(twice, payer)
            val tardy = shop.pay(late, payer)
            val scan = shop.scanFinalized(tardy)

            assertEquals(OrderStatus.PartiallyPaid(amount("4"), amount("6")), scan[partial].status)
            assertEquals(PAID, scan[over].status)
            assertEquals(listOf<Issue>(Issue.Overpaid(Signature(tooMuch), amount("2.000001"))), scan[over].issues)
            assertEquals(PAID, scan[twice].status)
            assertEquals(listOf<Issue>(Issue.DuplicatePayment(Signature(again), amount("3"))), scan[twice].issues)
            assertEquals(PAID, scan[late].status)
            assertEquals(listOf<Issue>(Issue.LatePayment(Signature(tardy))), scan[late].issues)
            assertEquals(OrderStatus.Expired, scan[unpaid].status)
            assertEquals(emptyList(), scan.result.strayTransfers)
        }

    @Test
    fun `another token and SOL under the reference are not a payment`(): Unit =
        runBlocking {
            val shop = Shop(network).open()
            val payer = payer()
            network.fund(payer.address, network.other, 100 * UNIT)
            network.fund(shop.merchant.address, network.other, 0)
            val token = shop.order("wrong-token", "5")
            val sol = shop.order("sol", "5")

            val wrong =
                network.send(
                    listOf(
                        Ix.transfer(
                            payer.address,
                            shop.merchant.address,
                            network.other.mint,
                            5 * UNIT,
                            6,
                            listOf(token.reference),
                        ),
                    ),
                    payer,
                )
            val native =
                network.send(
                    listOf(Ix.solTransfer(payer.address, shop.merchant.address, SOL, listOf(sol.reference))),
                    payer,
                )
            val scan = shop.scanFinalized(wrong, native)

            assertEquals(OrderStatus.AwaitingPayment, scan[token].status)
            val asset = Asset.SplToken(network.other.mint, associated = true)
            assertEquals(listOf<Issue>(Issue.WrongAsset(Signature(wrong), asset, amount("5"))), scan[token].issues)
            assertEquals(OrderStatus.AwaitingPayment, scan[sol].status)
            val lamports = TokenAmount(SOL.toULong(), 9)
            assertEquals(listOf<Issue>(Issue.WrongAsset(Signature(native), Asset.Sol, lamports)), scan[sol].issues)
        }

    @Test
    fun `a transfer without a reference is stray and only suggested`(): Unit =
        runBlocking {
            val shop = Shop(network).open()
            val payer = payer()
            val order = shop.order("forgot", "8")

            val signature =
                network.send(
                    listOf(
                        Ix.transfer(payer.address, shop.merchant.address, network.usdc.mint, 8 * UNIT, 6),
                    ),
                    payer,
                )
            val scan = shop.scanFinalized(signature)

            assertEquals(OrderStatus.AwaitingPayment, scan[order].status)
            val stray = scan.result.strayTransfers.single()
            assertEquals(signature, stray.transfer.signature.base58)
            assertEquals(listOf(order.id), stray.candidateOrderIds)
        }

    @Test
    fun `a failed transaction with the reference hides nothing and pays nothing`(): Unit =
        runBlocking {
            val shop = Shop(network).open()
            val payer = payer()
            val poor = payer(1)
            val order = shop.order("failed", "6")

            val instructions = shop.walletInstructions(order, poor)
            val failed =
                network.land(legacy(network.blockhash(), instructions, poor), skipPreflight = true, "finalized")
            assertNotEquals(JsonNull, network.status(failed)?.get("err"))
            val first = shop.scan()

            assertEquals(OrderStatus.AwaitingPayment, first[order].status)
            assertEquals(emptyList(), first.report.transfers)

            val good = shop.pay(order, payer)
            assertEquals(PAID, shop.scanFinalized(good)[order].status)
        }

    @Test
    fun `one transaction naming two orders is credited to neither`(): Unit =
        runBlocking {
            val shop = Shop(network).open()
            val payer = payer()
            val one = shop.order("one", "1")
            val two = shop.order("two", "2")

            val both = shop.walletInstructions(one, payer) + shop.walletInstructions(two, payer).last()
            val signature = network.send(both, payer)
            val scan = shop.scanFinalized(signature)

            listOf(one, two).forEach {
                assertEquals(OrderStatus.AwaitingPayment, scan[it].status)
                assertEquals(listOf<Issue>(Issue.Ambiguous(Signature(signature))), scan[it].issues)
            }
            assertEquals(3_000_000uL, scan.transfer(signature).amount.baseUnits)
        }

    @Test
    fun `a transfer made inside another program is found by the balance change`(): Unit =
        runBlocking {
            val shop = Shop(network).open()
            val order = shop.order("nested", "9")
            val merchant = shop.merchant.address
            network.fund(merchant, network.other, 0)
            val nestedOwner = associatedTokenAddress(merchant, network.other.mint)
            network.fund(nestedOwner, network.usdc, 9 * UNIT)
            val recover = Ix.recoverNested(merchant, network.other.mint, network.usdc.mint)
            val named = Instruction(recover.program, recover.accounts + Meta(order.reference), recover.data)

            val signature = network.send(listOf(named), shop.merchant)
            val scan = shop.scanFinalized(signature)

            val transaction = network.transaction(signature)
            val inner = transaction.getValue("meta").jsonObject.getValue("innerInstructions")
            assertNotEquals(0, inner.jsonArray.size)
            val outer =
                transaction
                    .getValue("transaction")
                    .jsonObject
                    .getValue("message")
                    .jsonObject
                    .getValue("instructions")
                    .jsonArray
            assertEquals(
                listOf("spl-associated-token-account"),
                outer.map { it.jsonObject["program"]?.jsonPrimitive?.content },
            )
            assertEquals(PAID, scan[order].status)
            // Closing the nested account also returns its rent to the wallet, which is reported as SOL.
            val (token, rent) = scan.report.transfers.partition { it.asset is Asset.SplToken }
            assertEquals(9_000_000uL, token.single().amount.baseUnits)
            assertEquals(null, token.single().payer)
            assertEquals(Asset.Sol, rent.single().asset)
        }

    @Test
    fun `money in the wrong token account does not pay, and moving it over is not a second arrival`(): Unit =
        runBlocking {
            val shop = Shop(network).open()
            val payer = payer()
            val order = shop.order("accounts", "4")
            val merchant = shop.merchant.address
            val mint = network.usdc.mint
            val stranger = Keypair().address
            network.fund(stranger, network.usdc, 0)
            val plain = Keypair()
            network.send(
                Ix.createPlainTokenAccount(payer.address, plain.address, merchant, mint, network.rent(165)),
                payer,
                listOf(plain),
            )

            fun redirected(
                instruction: Instruction,
                account: Int,
                to: Address,
            ) = Instruction(
                instruction.program,
                instruction.accounts.mapIndexed { i, meta -> if (i == account) Meta(to, writable = true) else meta },
                instruction.data,
            )
            val toStranger = Ix.transfer(payer.address, stranger, mint, 4 * UNIT, 6, listOf(order.reference))
            val toPlain = redirected(toStranger, DESTINATION, plain.address)

            val elsewhere = network.send(listOf(toStranger), payer)
            val aside = network.send(listOf(toPlain), payer)
            val first = shop.scanFinalized(elsewhere, aside)

            assertEquals(OrderStatus.AwaitingPayment, first[order].status)
            val asset = Asset.SplToken(mint, associated = false)
            assertEquals(listOf<Issue>(Issue.WrongAsset(Signature(aside), asset, amount("4"))), first[order].issues)

            val own = Ix.transfer(merchant, merchant, mint, 4 * UNIT, 6, listOf(order.reference))
            val moved = network.send(listOf(redirected(own, SOURCE, plain.address)), shop.merchant)
            val second = shop.scanFinalized(moved)

            assertEquals(4 * UNIT, network.balance(merchant, network.usdc))
            assertEquals(OrderStatus.AwaitingPayment, second[order].status)
            assertEquals(listOf(aside), second.report.transfers.map { it.signature.base58 })
        }

    @Test
    fun `a payment in a version 1 transaction is read`(): Unit =
        runBlocking {
            val shop = Shop(network).open()
            val payer = payer()
            val order = shop.order("v1", "3")
            val transfer = shop.walletInstructions(order, payer).last()

            val signature = network.land(v1(network.blockhash(), listOf(transfer), payer), commitment = "finalized")

            assertEquals("1", network.transaction(signature).getValue("version").toString())
            val scan = shop.scan()
            assertEquals(PAID, scan[order].status)
            assertEquals(payer.address, scan.transfer(signature).payer)
        }

    private fun amount(text: String): TokenAmount = TokenAmount.parse(text, 6)

    private fun payer(units: Long = 100 * UNIT): Keypair =
        network.wallet().also { runBlocking { network.fund(it.address, network.usdc, units) } }

    private companion object {
        @ClassRule
        @JvmField
        val network = LocalNetwork()
    }
}
