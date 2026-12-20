package io.github.pslyman.stylerunner

import androidx.activity.addCallback
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.material3.AlertDialog as MaterialAlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalView

internal val LocalHomeReset = compositionLocalOf<(() -> Unit)?> { null }

@Composable
internal fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
) {
    val reset by rememberUpdatedState(LocalHomeReset.current)
    MaterialAlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        title = title,
        text = {
            val view = LocalView.current
            if (reset != null) {
                // Dialog and Activity have separate Back dispatchers. Outside taps still just dismiss the dialog.
                DisposableEffect(view) {
                    val callback = view.findViewTreeOnBackPressedDispatcherOwner()
                        ?.onBackPressedDispatcher?.addCallback { reset?.invoke() }
                    onDispose { callback?.remove() }
                }
            }
            text()
        },
        dismissButton = dismissButton,
    )
}
