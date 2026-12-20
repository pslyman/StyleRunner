package io.github.pslyman.stylerunner

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class TileLabelPosition(@get:StringRes val label: Int, val alignment: Alignment, val textAlign: TextAlign) {
    CENTER(R.string.label_center, Alignment.Center, TextAlign.Center),
    TOP_LEFT(R.string.label_top_left, AbsoluteAlignment.TopLeft, TextAlign.Left),
    TOP_RIGHT(R.string.label_top_right, AbsoluteAlignment.TopRight, TextAlign.Right),
    BOTTOM_RIGHT(R.string.label_bottom_right, AbsoluteAlignment.BottomRight, TextAlign.Right),
    BOTTOM_LEFT(R.string.label_bottom_left, AbsoluteAlignment.BottomLeft, TextAlign.Left),
}

private enum class SettingsPage {
    COLORS, MOTION, TILE_LABELS, BACKGROUND, FONT_SIZES, ICON_PACK, TILE_CORNERS, HIDDEN_APPS, GESTURES, CONFIGURATION,
}

@Composable
internal fun LauncherSettings(
    store: HomeStore,
    apps: List<AppEntry>?,
    onPickBackground: () -> Unit,
    onAccessibilitySettings: () -> Unit,
    onConfigExport: () -> Unit,
    onConfigImport: () -> Unit,
    onClose: () -> Unit,
) {
    var page by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    val back = { page = null }
    when (page) {
        SettingsPage.COLORS -> AppearanceEditor(store.colors, onClose = back, onSave = store::updateColors)
        SettingsPage.MOTION -> MotionEditor(store.motionSettings, onChange = store::updateMotionSettings, onClose = back)
        SettingsPage.TILE_LABELS -> TileLabelPicker(store.tileLabelPosition, store::updateTileLabelPosition, back)
        SettingsPage.BACKGROUND -> BackgroundEditor(store, onPickBackground, back)
        SettingsPage.FONT_SIZES -> FontSizeEditor(store.fontSizes, store::updateFontSizes, back)
        SettingsPage.ICON_PACK -> IconPackPicker(store, onClose = back)
        SettingsPage.TILE_CORNERS -> TileCornerEditor(store, onClose = back)
        SettingsPage.HIDDEN_APPS -> HiddenAppsEditor(store, onClose = back)
        SettingsPage.GESTURES -> GestureEditor(store, apps, onAccessibilitySettings, onClose = back)
        SettingsPage.CONFIGURATION -> ConfigurationSettings(onConfigExport, onConfigImport, back)
        null -> AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.settings)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SettingsHeading(stringResource(R.string.appearance_section))
                    MenuAction(stringResource(R.string.home_background)) { page = SettingsPage.BACKGROUND }
                    MenuAction(stringResource(R.string.appearance)) { page = SettingsPage.COLORS }
                    MenuAction(stringResource(R.string.tile_corners), value = stringResource(R.string.corner_radius_dp, store.tileCornerRadius)) {
                        page = SettingsPage.TILE_CORNERS
                    }
                    MenuAction(stringResource(R.string.tile_label_position), value = stringResource(store.tileLabelPosition.label)) {
                        page = SettingsPage.TILE_LABELS
                    }
                    MenuAction(stringResource(R.string.font_sizes)) { page = SettingsPage.FONT_SIZES }
                    MenuAction(stringResource(R.string.icon_pack)) { page = SettingsPage.ICON_PACK }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    SettingsHeading(stringResource(R.string.controls_section))
                    ToggleOption(
                        stringResource(R.string.show_screen_headers), store.showScreenHeaders, onChange = store::updateScreenHeaders,
                    )
                    MenuAction(stringResource(R.string.motion)) { page = SettingsPage.MOTION }
                    MenuAction(stringResource(R.string.gestures)) { page = SettingsPage.GESTURES }
                    MenuAction(stringResource(R.string.configuration)) { page = SettingsPage.CONFIGURATION }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    SettingsHeading(stringResource(R.string.all_apps))
                    val drawer = store.drawerSettings
                    ToggleOption(stringResource(R.string.app_icon_grid), drawer.grid) {
                        store.updateDrawerSettings(drawer.copy(grid = it))
                    }
                    ToggleOption(stringResource(R.string.auto_keyboard), drawer.autoKeyboard) {
                        store.updateDrawerSettings(drawer.copy(autoKeyboard = it))
                    }
                    MenuAction(stringResource(R.string.hidden_apps), value = store.hiddenApps.size.toString()) {
                        page = SettingsPage.HIDDEN_APPS
                    }
                }
            },
            confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
        )
    }
}

@Composable
private fun ConfigurationSettings(onExport: () -> Unit, onImport: () -> Unit, onClose: () -> Unit) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.config_import)) },
            text = { Text(stringResource(R.string.config_import_confirmation)) },
            confirmButton = {
                TextButton(onClick = { confirming = false; onImport() }) {
                    Text(stringResource(R.string.config_choose_file))
                }
            },
            dismissButton = { CancelButton { confirming = false } },
        )
    } else {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.configuration)) },
            text = {
                Column {
                    MenuAction(stringResource(R.string.config_export), onClick = onExport)
                    MenuAction(stringResource(R.string.config_import)) { confirming = true }
                }
            },
            confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
        )
    }
}

@Composable
private fun SettingsHeading(title: String) {
    Text(
        title, Modifier.padding(vertical = 6.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
internal fun MenuAction(
    label: String,
    description: String? = null,
    value: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val textColor = MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = textColor.copy(alpha = if (enabled) 1f else 0.38f))
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall)
        }
        if (value != null) Text(value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun IconPackPicker(store: HomeStore, onClose: () -> Unit) {
    val packs by produceState<List<IconPackChoice>?>(null, store) {
        value = withContext(Dispatchers.IO) { store.iconPacks.installed() }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.icon_pack)) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                RadioOption(stringResource(R.string.system_icons), store.iconPackPackage == null) { store.setIconPack(null) }
                packs?.let { installed ->
                    for (pack in installed) {
                        RadioOption(pack.label, store.iconPackPackage == pack.packageName) { store.setIconPack(pack.packageName) }
                    }
                    if (installed.isEmpty()) Text(stringResource(R.string.no_icon_packs))
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
    )
}

@Composable
private fun TileLabelPicker(
    position: TileLabelPosition,
    onChange: (TileLabelPosition) -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.tile_label_position)) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                for (option in TileLabelPosition.entries) {
                    RadioOption(stringResource(option.label), option == position) { onChange(option) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
    )
}

@Composable
internal fun RadioOption(label: String, selected: Boolean, onChoose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onChoose).padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label)
    }
}
