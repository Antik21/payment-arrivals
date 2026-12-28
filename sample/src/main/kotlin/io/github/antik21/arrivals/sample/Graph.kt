package io.github.antik21.arrivals.sample

import android.content.Context
import android.os.SystemClock
import android.text.format.DateFormat
import android.util.Log
import androidx.room3.Room
import androidx.room3.RoomDatabase
import io.github.antik21.arrivals.OrderFactory
import io.github.antik21.arrivals.SystemTimeSource
import io.github.antik21.arrivals.nfc.PaymentTag
import io.github.antik21.arrivals.sample.chain.DeviceNetwork
import io.github.antik21.arrivals.sample.chain.RpcNodeChecks
import io.github.antik21.arrivals.sample.chain.RpcRefundChain
import io.github.antik21.arrivals.sample.chain.foreignNodes
import io.github.antik21.arrivals.sample.chain.nodeClient
import io.github.antik21.arrivals.sample.data.ArrivalsDatabase
import io.github.antik21.arrivals.sample.data.PreferenceSettings
import io.github.antik21.arrivals.sample.data.RoomOrderStore
import io.github.antik21.arrivals.sample.data.RoomPaymentStore
import io.github.antik21.arrivals.sample.data.RoomRefundStore
import io.github.antik21.arrivals.sample.data.databaseName
import io.github.antik21.arrivals.sample.logic.Board
import io.github.antik21.arrivals.sample.logic.Faults
import io.github.antik21.arrivals.sample.logic.Poller
import io.github.antik21.arrivals.sample.logic.RefundFlow
import io.github.antik21.arrivals.sample.logic.Uptime
import io.github.antik21.arrivals.sample.logic.faultHandler
import io.github.antik21.arrivals.sample.logic.faultSink
import io.github.antik21.arrivals.sample.logic.refundWatch
import io.github.antik21.arrivals.sample.logic.returns
import io.github.antik21.arrivals.sample.model.NfcUi
import io.github.antik21.arrivals.sample.present.uses24Hours
import io.github.antik21.arrivals.sample.wallet.MwaWallet
import io.github.antik21.arrivals.scan.Scanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import java.time.Duration
import java.util.UUID

private const val TAG = "Arrivals"

/** What lives as long as the process. */
class Graph(
    private val context: Context,
    val endpoint: Endpoint,
) {
    init {
        Faults.sink = faultSink(BuildConfig.DEBUG) { message, error -> Log.e(TAG, message, error) }
        // Asked at each use: the setting can change while the app runs.
        uses24Hours = { DateFormat.is24HourFormat(context) }
    }

    val time = SystemTimeSource
    val scope =
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + faultHandler)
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
    private val rpc = nodeClient(endpoint.cluster, fallbacks = endpoint.fallbacks)
    private val payments = RoomPaymentStore(database)
    private val orderStore = RoomOrderStore(database)
    private val refundStore = RoomRefundStore(database)
    private val scanner = Scanner(rpc, payments)
    private val uptime = Uptime { Duration.ofMillis(SystemClock.elapsedRealtime()) }

    val board =
        Board(
            orders = orderStore,
            payments = payments,
            refunds = refundStore,
            scan = { orders -> withContext(Dispatchers.Default) { scanner.scan(orders) } },
            factory = OrderFactory(),
            time = time,
            uptime = uptime,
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
    val poller =
        Poller(scope, resumed = board::resumed, returns = DeviceNetwork(context).returns(), now = uptime::elapsed) {
            board.poll()
        }

    /** Runs while the app is on screen: an open refund can be proven lost only for about a minute. */
    val refundWatch = refundWatch(scope) { withContext(Dispatchers.Default) { refunds.resolve() } }

    /** Asks every configured node which network it serves. */
    suspend fun foreignNodes(): List<String> =
        foreignNodes(listOf(endpoint.cluster.rpcUrl) + endpoint.fallbacks, rpc.checkNodes())

    fun nfc(): NfcUi {
        val state = PaymentTag.state(context)
        return when {
            !state.isHceSupported -> NfcUi.Unsupported
            !state.isNfcEnabled -> NfcUi.Off
            else -> NfcUi.Ready
        }
    }
}
