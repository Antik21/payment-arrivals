package io.github.antik21.arrivals.sample.designsystem

import android.view.Window
import android.view.WindowManager.LayoutParams
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.LifecycleResumeEffect

/** The window at full brightness while this is shown and the screen is in front: a camera reads it. */
@Composable
fun FullBrightness() {
    val window = LocalActivity.current?.window ?: return
    LifecycleResumeEffect(window) {
        window.brightness(LayoutParams.BRIGHTNESS_OVERRIDE_FULL)
        onPauseOrDispose { window.brightness(LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }
    }
}

private fun Window.brightness(value: Float) {
    attributes = attributes.apply { screenBrightness = value }
}
