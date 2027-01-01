package io.github.antik21.arrivals.sample.ui.about

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.antik21.arrivals.sample.R
import io.github.antik21.arrivals.sample.designsystem.ErrorState
import io.github.antik21.arrivals.sample.designsystem.ScreenFrame

/** No retry: it is a matter of configuration, and the saved payments stay as they are. */
@Composable
fun OtherClusterScreen() {
    ScreenFrame(stringResource(R.string.app_name)) {
        ErrorState(stringResource(R.string.other_cluster_title), stringResource(R.string.other_cluster_about))
    }
}
