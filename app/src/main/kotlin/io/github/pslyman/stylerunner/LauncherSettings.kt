package io.github.pslyman.stylerunner

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class TileLabelPosition(
    @get:StringRes val label: Int,
    val alignment: Alignment,
    val textAlign: TextAlign,
    val atTop: Boolean = false,
) {
    CENTER(R.string.label_center, Alignment.Center, TextAlign.Center),
    TOP_LEFT(R.string.label_top_left, AbsoluteAlignment.TopLeft, TextAlign.Left, atTop = true),
    TOP_CENTER(R.string.label_top_center, Alignment.TopCenter, TextAlign.Center, atTop = true),
    TOP_RIGHT(R.string.label_top_right, AbsoluteAlignment.TopRight, TextAlign.Right, atTop = true),
    BOTTOM_RIGHT(R.string.label_bottom_right, AbsoluteAlignment.BottomRight, TextAlign.Right),
    BOTTOM_CENTER(R.string.label_bottom_center, Alignment.BottomCenter, TextAlign.Center),
    BOTTOM_LEFT(R.string.label_bottom_left, AbsoluteAlignment.BottomLeft, TextAlign.Left),
}

private enum class SettingsPage(@get:StringRes val title: Int, val parent: SettingsPage? = null) {
    THEME(R.string.home_theme),
    BACKGROUND(R.string.home_background),
    COLORS(R.string.appearance),
    TILE_STYLE(R.string.tile_style),
    HEADERS(R.string.screen_headers),
    MOTION(R.string.motion),
    GESTURES(R.string.gestures),
    DRAWER(R.string.all_apps),
    CONFIGURATION(R.string.configuration),
    AERO(R.string.aero_appearance, COLORS),
    TILE_LABELS(R.string.tile_label_position, TILE_STYLE),
    FONT_SIZES(R.string.font_sizes, TILE_STYLE),
    ICON_PACK(R.string.icon_pack, TILE_STYLE),
    TILE_CORNERS(R.string.tile_corners, TILE_STYLE),
    HIDDEN_APPS(R.string.hidden_apps, DRAWER),
}

@Composable
internal fun LauncherSettings(
    store: HomeStore,
    apps: List<AppEntry>?,
    wallpaperAccent: Int,
    onPickBackground: () -> Unit,
    onAccessibilitySettings: () -> Unit,
    onConfigExport: () -> Unit,
    onConfigImport: () -> Unit,
    onClose: () -> Unit,
) {
    var page by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    val mainScroll = rememberScrollState()
    val back = { page = page?.parent }
    val open: (SettingsPage) -> Unit = { page = it }
    when (page) {
        SettingsPage.THEME -> ThemePicker(store, back)
        SettingsPage.AERO -> AeroEditor(store, wallpaperAccent, back)
        SettingsPage.HEADERS -> ScreenHeaderPicker(store.screenHeaders, store::updateScreenHeaders, back)
        SettingsPage.COLORS -> AppearanceEditor(
            store.colors, store.aero.enabled, onAero = { open(SettingsPage.AERO) },
            onClose = back, onSave = store::updateColors,
        )
        SettingsPage.MOTION -> MotionEditor(store.motionSettings, onChange = store::updateMotionSettings, onClose = back)
        SettingsPage.TILE_LABELS -> TileLabelPicker(store.tileLabelPosition, store::updateTileLabelPosition, back)
        SettingsPage.BACKGROUND -> BackgroundEditor(store, onPickBackground, back)
        SettingsPage.FONT_SIZES -> FontSizeEditor(store.fontSizes, store::updateFontSizes, back)
        SettingsPage.ICON_PACK -> IconPackPicker(store, onClose = back)
        SettingsPage.TILE_CORNERS -> TileCornerEditor(store, onClose = back)
        SettingsPage.HIDDEN_APPS -> HiddenAppsEditor(store, onClose = back)
        SettingsPage.GESTURES -> GestureEditor(store, apps, onAccessibilitySettings, onClose = back)
        SettingsPage.CONFIGURATION -> ConfigurationSettings(onConfigExport, onConfigImport, back)
        SettingsPage.TILE_STYLE -> SettingsMenu(R.string.tile_style, onClose = back) {
            SettingsLink(SettingsPage.TILE_CORNERS, stringResource(R.string.corner_radius_dp, store.tileCornerRadius), open)
            SettingsLink(SettingsPage.TILE_LABELS, stringResource(store.tileLabelPosition.label), open)
            SettingsLink(SettingsPage.FONT_SIZES, stringResource(R.string.font_sizes_description), open)
            SettingsLink(SettingsPage.ICON_PACK, onChoose = open)
            ToggleOption(stringResource(R.string.compact_home_margins), store.compactHomeMargins, onChange = store::setCompactHomeMargins)
        }
        SettingsPage.DRAWER -> SettingsMenu(R.string.all_apps, onClose = back) {
            val drawer = store.drawerSettings
            ToggleOption(stringResource(R.string.app_icon_grid), drawer.grid) {
                store.updateDrawerSettings(drawer.copy(grid = it))
            }
            ToggleOption(stringResource(R.string.app_list_icons), drawer.listIcons) {
                store.updateDrawerSettings(drawer.copy(listIcons = it))
            }
            ToggleOption(stringResource(R.string.auto_keyboard), drawer.autoKeyboard) {
                store.updateDrawerSettings(drawer.copy(autoKeyboard = it))
            }
            ToggleOption(stringResource(R.string.search_hidden_apps), drawer.searchHiddenApps) {
                store.updateDrawerSettings(drawer.copy(searchHiddenApps = it))
            }
            SettingsLink(SettingsPage.HIDDEN_APPS, onChoose = open)
        }
        null -> SettingsMenu(R.string.settings, mainScroll, onClose) {
            SettingsHeading(stringResource(R.string.appearance_section))
            val theme = HomeThemePreset.entries.firstOrNull { it.matches(store) }
            SettingsLink(SettingsPage.THEME, stringResource(theme?.label ?: R.string.theme_custom), open)
            val background = when {
                store.usesSystemWallpaper -> R.string.system_wallpaper
                store.background.visibleImage != null -> R.string.background_image
                else -> R.string.solid_background_color
            }
            SettingsLink(SettingsPage.BACKGROUND, stringResource(background), open)
            SettingsLink(SettingsPage.COLORS, stringResource(R.string.colors_description), open)
            SettingsLink(SettingsPage.TILE_STYLE, stringResource(R.string.tile_style_description), open)
            SettingsLink(SettingsPage.HEADERS, stringResource(store.screenHeaders.label), open)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SettingsHeading(stringResource(R.string.controls_section))
            SettingsLink(SettingsPage.MOTION, stringResource(R.string.motion_description), open)
            SettingsLink(SettingsPage.GESTURES, onChoose = open)
            SettingsLink(SettingsPage.DRAWER, stringResource(R.string.drawer_settings_description), open)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SettingsLink(SettingsPage.CONFIGURATION, stringResource(R.string.backup_description), open)
        }
    }
}

@Composable
private fun SettingsLink(page: SettingsPage, description: String? = null, onChoose: (SettingsPage) -> Unit) {
    MenuAction(stringResource(page.title), description = description, opensPage = true) { onChoose(page) }
}

@Composable
private fun SettingsMenu(
    @StringRes title: Int,
    scroll: ScrollState = rememberScrollState(),
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(title)) },
        text = { Column(Modifier.verticalScroll(scroll), content = content) },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
    )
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
        SettingsMenu(R.string.configuration, onClose = onClose) {
            MenuAction(
                stringResource(R.string.config_export), stringResource(R.string.config_export_description),
                opensPage = true, onClick = onExport,
            )
            MenuAction(
                stringResource(R.string.config_import), stringResource(R.string.config_import_description),
                opensPage = true,
            ) { confirming = true }
        }
    }
}

@Composable
internal fun SettingsHeading(title: String) {
    Text(
        title, Modifier.padding(vertical = 6.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
internal fun MenuAction(
    label: String,
    description: String? = null,
    opensPage: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val alpha = if (enabled) 1f else 0.38f
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface.copy(alpha = alpha))
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant.copy(alpha = alpha))
            }
        }
        if (opensPage) MenuChevron(enabled)
    }
}

@Composable
internal fun MenuChevron(enabled: Boolean = true) {
    Icon(
        painterResource(R.drawable.ic_chevron_end), contentDescription = null,
        modifier = Modifier.size(20.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.38f),
    )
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
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Column(Modifier.selectableGroup()) {
                    RadioOption(stringResource(R.string.system_icons), store.iconPackPackage == null) { store.setIconPack(null) }
                    packs?.let { installed ->
                        for (pack in installed) {
                            RadioOption(pack.label, store.iconPackPackage == pack.packageName) { store.setIconPack(pack.packageName) }
                        }
                        if (installed.isEmpty()) Text(stringResource(R.string.no_icon_packs))
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SettingsHeading(stringResource(R.string.icon_pack_scope))
                Column(Modifier.selectableGroup()) {
                    for (scope in IconPackScope.entries) {
                        RadioOption(stringResource(scope.label), store.iconPackScope == scope) {
                            store.setIconPackScope(scope)
                        }
                    }
                }
                Text(stringResource(R.string.icon_pack_scope_description), style = MaterialTheme.typography.bodySmall)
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
internal fun RadioOption(label: String, selected: Boolean, description: String? = null, onChoose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onChoose).padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.weight(1f)) {
            Text(label)
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
