@file:OptIn(ExperimentalMaterial3Api::class)

package io.github.antik21.arrivals.sample.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId

/**
 * A task in a bottom sheet. While [locked], a swipe, a tap outside and the back gesture leave it open.
 */
@Composable
fun TaskSheet(
    locked: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isLocked by rememberUpdatedState(locked)
    val state =
        rememberBottomSheetState(
            SheetValue.Hidden,
            setOf(SheetValue.Hidden, SheetValue.Expanded),
            { it != SheetValue.Hidden || !isLocked },
        )
    ModalBottomSheet(
        onDismissRequest = { if (!isLocked) onDismiss() },
        modifier = modifier,
        sheetState = state,
        sheetGesturesEnabled = !locked,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !locked),
    ) { TaskSheetBody(content = content) }
}

/** What is inside the sheet, apart so that it can be previewed. */
@Composable
fun TaskSheetBody(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            // The sheet is a window of its own, so the screen's setting does not reach it.
            .semantics { testTagsAsResourceId = true }
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(Arrivals.spacing.l),
        verticalArrangement = Arrangement.spacedBy(Arrivals.spacing.m),
        content = content,
    )
}
