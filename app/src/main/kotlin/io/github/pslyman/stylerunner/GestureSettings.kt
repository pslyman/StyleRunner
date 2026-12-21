package io.github.pslyman.stylerunner

import android.content.ComponentName
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource

internal enum class GestureAction(@get:StringRes val label: Int) {
    DRAWER(R.string.all_apps),
    NOTIFICATIONS(R.string.gesture_notifications),
    LOCK(R.string.gesture_lock),
    QUICK_SETTINGS(R.string.gesture_quick_settings),
    OVERVIEW(R.string.gesture_overview),
    APP(R.string.gesture_open_app),
    NONE(R.string.gesture_none),
}

internal enum class HomeGesture(@get:StringRes val label: Int, val defaultAction: GestureAction) {
    UP(R.string.gesture_up, GestureAction.DRAWER),
    DOWN(R.string.gesture_down, GestureAction.NOTIFICATIONS),
    EMPTY_DOUBLE_TAP(R.string.gesture_empty_double_tap, GestureAction.LOCK),
}

internal data class GestureBinding(val action: GestureAction, val component: ComponentName? = null)

@Composable
internal fun GestureEditor(
    store: HomeStore,
    apps: List<AppEntry>?,
    onAccessibilitySettings: () -> Unit,
    onClose: () -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf<HomeGesture?>(null) }
    var pickingApp by rememberSaveable { mutableStateOf(false) }
    val gesture = selected
    if (pickingApp && gesture != null) {
        AppPicker(apps, store.aliases, initialGrid = false, multiple = false, onClose = { pickingApp = false }) {
            store.setGesture(gesture, GestureBinding(GestureAction.APP, it.single().component))
            pickingApp = false
            selected = null
        }
    } else if (gesture != null) {
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(stringResource(gesture.label)) },
            text = {
                Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                    for (action in GestureAction.entries) {
                        RadioOption(stringResource(action.label), action == store.gestures.getValue(gesture).action) {
                            if (action == GestureAction.APP) {
                                pickingApp = true
                            } else {
                                store.setGesture(gesture, GestureBinding(action))
                                selected = null
                            }
                        }
                    }
                }
            },
            confirmButton = { CancelButton { selected = null } },
        )
    } else {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.gestures)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (item in HomeGesture.entries) {
                        val binding = store.gestures.getValue(item)
                        val target = binding.component
                        val value = if (target == null) stringResource(binding.action.label) else {
                            store.aliases[target.flattenToString()]
                                ?: apps?.find { it.component == target }?.label
                                ?: target.packageName
                        }
                        MenuAction(stringResource(item.label), description = value, opensPage = true) { selected = item }
                    }
                    Text(stringResource(R.string.gesture_service_description), style = MaterialTheme.typography.bodySmall)
                    MenuAction(stringResource(R.string.accessibility_settings), opensPage = true, onClick = onAccessibilitySettings)
                }
            },
            confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
        )
    }
}
