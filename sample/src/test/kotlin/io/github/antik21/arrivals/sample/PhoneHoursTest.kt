package io.github.antik21.arrivals.sample

import android.provider.Settings
import io.github.antik21.arrivals.Cluster
import io.github.antik21.arrivals.Token
import io.github.antik21.arrivals.sample.present.formatClock
import io.github.antik21.arrivals.sample.present.formatTime
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals

/** The texts are English; whether the day has 12 or 24 hours is the phone owner's choice. */
@RunWith(RobolectricTestRunner::class)
class PhoneHoursTest {
    private val moment = Instant.parse("2026-12-28T17:05:00Z")

    private fun phoneSetTo(hours: String) {
        val app = RuntimeEnvironment.getApplication()
        Settings.System.putString(app.contentResolver, Settings.System.TIME_12_24, hours)
        Graph(app, Endpoint(Cluster("devnet", "http://127.0.0.1:1", Cluster.DEVNET.genesisHash), Token.DEVNET_USDC))
    }

    @Test
    fun timesFollowTheSettingOfThePhone() {
        phoneSetTo("24")
        assertEquals("17:05", formatClock(moment, ZoneOffset.UTC))
        assertEquals("Dec 28, 2026, 17:05", formatTime(moment, ZoneOffset.UTC))

        phoneSetTo("12")
        assertEquals("5:05\u202FPM", formatClock(moment, ZoneOffset.UTC))
        assertEquals("Dec 28, 2026, 5:05\u202FPM", formatTime(moment, ZoneOffset.UTC))
    }
}
