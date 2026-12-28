package io.github.antik21.arrivals.sample

import android.content.Context
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.room3.Room
import androidx.room3.RoomDatabase
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.SystemTimeSource
import io.github.antik21.arrivals.nfc.PaymentTag
import io.github.antik21.arrivals.sample.chain.RpcNodeChecks
import io.github.antik21.arrivals.sample.chain.RpcRefundChain
import io.github.antik21.arrivals.sample.chain.nodeClient
import io.github.antik21.arrivals.sample.data.ArrivalsDatabase
import io.github.antik21.arrivals.sample.data.PreferenceSettings
import io.github.antik21.arrivals.sample.data.RoomOrderStore
import io.github.antik21.arrivals.sample.data.RoomPaymentStore
import io.github.antik21.arrivals.sample.data.RoomRefundStore
import io.github.antik21.arrivals.sample.data.databaseName
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.PollResult
import io.github.antik21.arrivals.sample.logic.Poller
import io.github.antik21.arrivals.sample.logic.REFUND_PACE
import io.github.antik21.arrivals.sample.logic.RefundFlow
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.present.uses24Hours
import io.github.antik21.arrivals.sample.wallet.MwaWallet
import io.github.antik21.arrivals.scan.Scanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import java.time.Duration
import java.util.UUID

/** What lives as long as the process. */
class Graph(
    private val context: Context,
    val endpoint: Endpoint,
) {
    init {
        // Asked at each use: the setting can change while the app runs.
        uses24Hours = { DateFormat.is24HourFormat(context) }
    }

    val time = SystemTimeSource
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings = PreferenceSettings(context.getSharedPreferences("settings", Context.MODE_PRIVATE))
    val wallet = MwaWallet()

    private val database =
        Room
            .databaseBuilder(
                context,
                ArrivalsDatabase::class.java,
                databaseName(endpoint.cluster.genesisHash),
            )
            // A rollback journal is synced on every commit: a refund intent must outlive a power cut.
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
    private val rpc = nodeClient(endpoint.cluster)
    private val payments = RoomPaymentStore(database)
    private val orderStore = RoomOrderStore(database)
    private val refundStore = RoomRefundStore(database)
    private val scanner = Scanner(rpc, payments)

    val board =
        Board(
            orders = orderStore,
            payments = payments,
            refunds = refundStore,
            scan = { orders -> withContext(Dispatchers.Default) { scanner.scan(orders) } },
            factory = OrderFactory(),
            time = time,
            uptime = { Duration.ofMillis(SystemClock.elapsedRealtime()) },
            newId = { UUID.randomUUID().toString().take(13) },
        )

    val nodes = RpcNodeChecks(rpc)

    private val chain = RpcRefundChain(rpc)
    val refunds =
        RefundFlow(
            store = refundStore,
            chain = chain,
            recovery = chain,
            wallet = wallet,
            time = time,
            newId = { UUID.randomUUID().toString() },
            changed = board::reloadRefunds,
            orders = orderStore::all,
            transfers = payments::transfers,
        )

    /** Runs while a screen shows orders. */
    val poller = Poller(scope, resumed = board::resumed) { board.poll() }

    /** Runs while the app is on screen: an open refund can be proven lost only for about a minute. */
    val refundWatch =
        Poller(scope, pace = { _, _ -> REFUND_PACE }) {
            try {
                withContext(Dispatchers.Default) { refunds.resolve() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Storage or node trouble leaves the refund open; the next round asks again.
            }
            PollResult(backOff = false)
        }

    fun nfc(): NfcUi {
        val state = PaymentTag.state(context)
        return when {
            !state.isHceSupported -> NfcUi.Unsupported
            !state.isNfcEnabled -> NfcUi.Off
            else -> NfcUi.Ready
        }
    }
}
