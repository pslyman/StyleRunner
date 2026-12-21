package io.github.pslyman.stylerunner

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import java.util.Locale

internal enum class ColorTarget { TILE, TEXT }

@Composable
internal fun AppearanceEditor(
    colors: HomeColors, aeroEnabled: Boolean, onAero: () -> Unit, onClose: () -> Unit, onSave: (HomeColors) -> Unit,
) {
    var target by rememberSaveable { mutableStateOf<ColorTarget?>(null) }
    var showGradient by rememberSaveable { mutableStateOf(false) }
    if (showGradient) {
        TileGradientEditor(colors.gradient, onChange = { onSave(colors.copy(gradient = it)) }, onClose = { showGradient = false })
        return
    }
    val selected = target
    if (selected != null) {
        val isTile = selected == ColorTarget.TILE
        ColorPicker(
            title = stringResource(if (isTile) R.string.base_tile_color else R.string.base_text_color),
            current = if (isTile) colors.tile else colors.text,
            fallback = if (isTile) DEFAULT_TILE_COLOR else DEFAULT_TEXT_COLOR,
            resetLabel = stringResource(R.string.default_color),
            onClose = { target = null },
            onSave = { color ->
                val updated = if (isTile) {
                    colors.copy(tile = color ?: DEFAULT_TILE_COLOR)
                } else {
                    colors.copy(text = color ?: DEFAULT_TEXT_COLOR)
                }
                onSave(updated)
                target = null
            },
        )
    } else {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.appearance)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ColorOption(stringResource(R.string.base_tile_color), colors.tile) { target = ColorTarget.TILE }
                    ColorOption(stringResource(R.string.base_text_color), colors.text) { target = ColorTarget.TEXT }
                    MenuAction(
                        stringResource(R.string.tile_gradient),
                        stringResource(if (colors.gradient.enabled) R.string.setting_on else R.string.setting_off),
                        opensPage = true,
                    ) { showGradient = true }
                    MenuAction(
                        stringResource(R.string.aero_appearance),
                        stringResource(if (aeroEnabled) R.string.setting_on else R.string.setting_off),
                        opensPage = true, onClick = onAero,
                    )
                }
            },
            confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
        )
    }
}

@Composable
internal fun ColorOption(label: String, color: Int, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Swatch(color, Modifier.size(24.dp))
        Text(
            label, Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
        )
        MenuChevron(enabled)
    }
}

@Composable
internal fun ColorPicker(
    title: String,
    current: Int?,
    fallback: Int,
    resetLabel: String,
    allowTransparent: Boolean = false,
    presets: List<Int> = colorPresets,
    onClose: () -> Unit,
    onSave: (Int?) -> Unit,
) {
    val transparent = allowTransparent && current == android.graphics.Color.TRANSPARENT
    var input by rememberSaveable(current, fallback) {
        mutableStateOf(if (transparent) "" else (current ?: fallback).hexColor())
    }
    val color = input.trim().removePrefix("#")
        .takeIf { it.length == 6 && it.all { digit -> digit.digitToIntOrNull(16) != null } }?.toIntOrNull(16)
        ?.or(0xFF000000.toInt())
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (preset in presets) {
                        Box(
                            Modifier.size(48.dp).semantics { contentDescription = preset.hexColor() }
                                .clickable(role = Role.Button) { input = preset.hexColor() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Swatch(preset, Modifier.size(30.dp))
                        }
                    }
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.hex_color)) },
                    placeholder = if (transparent) {
                        { Text(stringResource(R.string.transparent_color)) }
                    } else null,
                    leadingIcon = { Swatch(color ?: current ?: fallback, Modifier.size(22.dp)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    isError = color == null && input.isNotBlank(),
                )
                if (allowTransparent) {
                    TextButton(onClick = { onSave(android.graphics.Color.TRANSPARENT) }) {
                        Text(stringResource(R.string.transparent_color))
                    }
                }
                TextButton(onClick = { onSave(null) }) { Text(resetLabel) }
            }
        },
        confirmButton = {
            TextButton(enabled = color != null, onClick = { onSave(color) }) {
                Text(stringResource(R.string.save_tile))
            }
        },
        dismissButton = { CancelButton(onClose) },
    )
}

@Composable
private fun Swatch(color: Int, modifier: Modifier) {
    Box(modifier.background(Color(color)).border(1.dp, MaterialTheme.colorScheme.outline, RectangleShape))
}

private val colorPresets = listOf(
    DEFAULT_TILE_COLOR, 0xFF2262B3.toInt(), 0xFFB63156.toInt(), 0xFFF1B85B.toInt(), DEFAULT_TEXT_COLOR,
)

private fun Int.hexColor() = "#%06X".format(Locale.ROOT, this and 0xFFFFFF)
