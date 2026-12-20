package io.github.pslyman.stylerunner

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

enum class TileLaunch(val label: Int) {
    TILE_FEEDBACK(R.string.launch_tile_feedback),
    SYSTEM(R.string.launch_system),
    SCALE(R.string.launch_scale),
    CLIP(R.string.launch_clip);

    companion object {
        val available = if (Build.VERSION.SDK_INT >= 36) listOf(TILE_FEEDBACK, SYSTEM) else entries
    }
}

data class MotionSettings(val bendTiles: Boolean, val launch: TileLaunch, val returnToTile: Boolean)

@Composable
internal fun MotionEditor(settings: MotionSettings, onChange: (MotionSettings) -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.motion)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ToggleOption(stringResource(R.string.bend_tiles), settings.bendTiles) {
                    onChange(settings.copy(bendTiles = it))
                }
                Text(
                    stringResource(R.string.tile_launch_style),
                    Modifier.padding(top = 12.dp),
                    style = MaterialTheme.typography.titleSmall,
                )
                Column(Modifier.selectableGroup()) {
                    for (launch in TileLaunch.available) {
                        val selected = launch == settings.launch
                        Row(
                            Modifier.fillMaxWidth().selectable(
                                selected, role = Role.RadioButton, onClick = { onChange(settings.copy(launch = launch)) },
                            ).padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Text(stringResource(launch.label))
                        }
                    }
                }
                if (settings.launch == TileLaunch.TILE_FEEDBACK) {
                    Text(stringResource(R.string.launch_tile_feedback_description), style = MaterialTheme.typography.bodySmall)
                }
                ToggleOption(stringResource(R.string.return_to_tile), settings.returnToTile) {
                    onChange(settings.copy(returnToTile = it))
                }
                Text(stringResource(R.string.return_to_tile_description), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
    )
}
