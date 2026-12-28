package io.github.antik21.arrivals.sample.demo

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.antik21.arrivals.sample.BuildConfig
import io.github.antik21.arrivals.sample.designsystem.ArrivalsTheme
import io.github.antik21.arrivals.sample.model.OrderStatusUi
import io.github.antik21.arrivals.sample.present.inTextLanguage
import io.github.antik21.arrivals.sample.ui.about.AboutScreen
import io.github.antik21.arrivals.sample.ui.request.RequestActions
import io.github.antik21.arrivals.sample.ui.request.RequestScreen
import kotlinx.coroutines.delay

private const val STEP_MILLIS = 4_000L

/**
 * Debug builds only. Extras: `screen` = play (default), request, details, history, new, setup or about;
 * `state` = a key of that screen's states.
 */
class ArrivalDemoActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(newBase.inTextLanguage())

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val screen = intent.getStringExtra("screen")
        val state = intent.getStringExtra("state")
        setContent {
            ArrivalsTheme {
                when (screen) {
                    "request" -> RequestDemo(state ?: "waiting")
                    "details" -> DetailsDemo(state ?: "final")
                    "history" -> HistoryDemo(state ?: "list")
                    "new" -> NewRequestDemo(state ?: "empty")
                    "setup" -> SetupDemo(state ?: "first")
                    "about" -> AboutScreen(BuildConfig.VERSION_NAME, {})
                    else -> Play()
                }
            }
        }
    }
}

@Composable
private fun RequestDemo(name: String) {
    var revealed by rememberSaveable { mutableStateOf(false) }
    val state = requestStates[name] ?: requestStates.getValue("waiting")
    RequestScreen(
        if (revealed) state.copy(codeRevealed = true) else state,
        RequestActions({}, {}, {}, {}, {}, onShowCodeAnyway = { revealed = true }),
    )
}

/** Waiting, paid but not final, final. A rotation keeps the step; "New request" starts over. */
@Composable
private fun Play() {
    var step by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(step) {
        if (step < 2) {
            delay(STEP_MILLIS)
            step++
        }
    }
    val waiting = requestStates.getValue("waiting")
    val status =
        when (step) {
            0 -> OrderStatusUi.AwaitingPayment
            1 -> OrderStatusUi.Paid(finalized = false)
            else -> OrderStatusUi.Paid(finalized = true)
        }
    RequestScreen(waiting.copy(status = status), RequestActions({}, {}, { step = 0 }, {}, {}, {}))
}
