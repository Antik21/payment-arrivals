package io.github.antik21.arrivals.sample

import android.app.Activity
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.LayoutDirection
import io.github.antik21.arrivals.sample.present.formatClock
import io.github.antik21.arrivals.sample.present.formatDay
import io.github.antik21.arrivals.sample.present.formatTime
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The texts are English only, so the app reads the same on a phone set to any language. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "ar-rEG-ldrtl")
class AnyLanguageTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun anArabicPhoneStillLaysOutLeftToRight() {
        var direction: LayoutDirection? = null

        compose.setContent { direction = LocalLayoutDirection.current }
        compose.waitForIdle()

        assertEquals(LayoutDirection.Ltr, direction)
    }

    @Test
    fun datesAreInTheLanguageOfTheTexts() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("ar-EG"))
        try {
            val moment = Instant.parse("2026-12-28T17:05:00Z")

            assertEquals("Dec 28, 2026", formatDay(moment, ZoneOffset.UTC))
            assertEquals("5:05\u202FPM", formatClock(moment, ZoneOffset.UTC))
            assertEquals("Dec 28, 2026, 5:05\u202FPM", formatTime(moment, ZoneOffset.UTC))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun anArabicPhoneCountsInTheLanguageOfTheTexts() = assertEnglishCounts(launch().get())

    @Test
    @Config(qualifiers = "ru-rRU")
    fun aRussianPhoneCountsInTheLanguageOfTheTexts() = assertEnglishCounts(launch().get())

    @Test
    fun aConfigurationChangeIsStillApplied() {
        val screen = launch()

        RuntimeEnvironment.setQualifiers("+fr-rFR-land-night")
        RuntimeEnvironment.setFontScale(1.5f)
        screen.configurationChange()

        val now = screen.get().resources.configuration
        assertEquals(Configuration.ORIENTATION_LANDSCAPE, now.orientation)
        assertEquals(Configuration.UI_MODE_NIGHT_YES, now.uiMode and Configuration.UI_MODE_NIGHT_MASK)
        assertEquals(1.5f, now.fontScale)
        assertEnglishCounts(screen.get())
    }

    private fun launch() = Robolectric.buildActivity(MainActivity::class.java).setup()

    /** 21 is "one" to Russian and "many" to Arabic rules, and Arabic writes it with other digits. */
    private fun assertEnglishCounts(screen: Activity) {
        fun counted(
            id: Int,
            count: Int,
        ) = screen.resources.getQuantityString(id, count, count)

        assertEquals("1 issue to review", counted(R.plurals.issue_count, 1))
        assertEquals("2 issues to review", counted(R.plurals.issue_count, 2))
        assertEquals("21 issues to review", counted(R.plurals.issue_count, 21))
        assertTrue(counted(R.plurals.refund_counted, 1).startsWith("One refund of this amount"))
        assertTrue(counted(R.plurals.refund_counted, 2).startsWith("2 refunds of this amount"))
        assertTrue(counted(R.plurals.refund_counted, 21).startsWith("21 refunds of this amount"))
    }
}
