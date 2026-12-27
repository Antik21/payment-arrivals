package io.github.antik21.arrivals.sample

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.solana.mobilewalletadapter.clientlib.ActivityResultSender
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.navigation.ArrivalsNavHost

class MainActivity : ComponentActivity() {
    private var sender: ActivityResultSender? = null
    private var graph: Graph? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = (application as ArrivalsApp).graph(endpointFrom(intent)).also { graph = it }
        // Registers for an activity result, which is only possible before the activity is started.
        sender = ActivityResultSender(this).also { graph.wallet.sender = it }
        setContent {
            ArrivalsTheme { ArrivalsNavHost(graph) }
        }
    }

    override fun onDestroy() {
        graph?.wallet?.let { if (it.sender === sender) it.sender = null }
        super.onDestroy()
    }
}
