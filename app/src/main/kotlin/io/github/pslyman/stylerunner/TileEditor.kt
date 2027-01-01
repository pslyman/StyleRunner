package io.github.pslyman.stylerunner

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
internal fun ColumnPicker(page: HomePage, onClose: () -> Unit, onSelect: (HomePage) -> Unit) {
    val widest = page.tiles.maxOfOrNull(Tile::columns) ?: 1
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.columns_title)) },
        text = {
            Column {
                for (columns in 2..5) {
                    TextButton(
                        enabled = columns >= widest && columns != page.columns,
                        onClick = { page.withColumns(columns)?.let(onSelect) },
                    ) { Text(pluralStringResource(R.plurals.grid_columns, columns, columns)) }
                }
                if (widest > 2) Text(stringResource(R.string.columns_limited))
            }
        },
        confirmButton = { CancelButton(onClose) },
    )
}

@Composable
internal fun TileEditor(
    page: HomePage,
    cell: Cell,
    region: GridRegion?,
    tile: Tile?,
    apps: List<AppEntry>?,
    aliases: Map<String, String>,
    appGrid: Boolean,
    colors: HomeColors,
    widgets: HomeWidgets,
    noteFiles: NoteFiles,
    onClose: () -> Unit,
    onSave: (Tile, String?) -> Unit,
    onBatch: (Tile, List<TileContent.Shortcut>) -> Unit,
    onRemove: (Tile) -> Unit,
) {
    var picker by remember { mutableStateOf<TileType?>(null) }
    var pickedApp by remember { mutableStateOf<AppEntry?>(null) }
    var pickedWidget by remember { mutableStateOf<WidgetChoice?>(null) }
    var pickedBuiltIn by remember { mutableStateOf<TileContent?>(null) }
    val app = pickedApp
    val widget = pickedWidget
    val current = tile?.content
    val builtIn = pickedBuiltIn
    when {
        tile != null && current is TileContent.Shortcut -> ShortcutOptions(
            page = page,
            initial = tile,
            appName = apps?.find { it.component == current.component }?.label ?: current.label,
            alias = aliases[current.component.flattenToString()].orEmpty(),
            colors = colors,
            onClose = onClose,
            onRemove = { onRemove(tile) },
            onSave = onSave,
            iconOptions = {
                AppIconOptions(current.component, apps?.find { it.component == current.component }, current.label)
            },
        )
        current is TileContent.Folder || builtIn is TileContent.Folder -> FolderOptions(
            page,
            tile ?: Tile(cell, checkNotNull(builtIn), region?.columns ?: 1, region?.rows ?: 1),
            apps, aliases, appGrid, onClose,
            onRemove = tile?.let { { onRemove(it) } },
            onSave = { onSave(it, null) },
        )
        tile != null && current != null -> WidgetOptions(
            page, tile, colors, noteFiles, onClose,
            canLaunchProvider = current is TileContent.Widget && widgets.providerApp(current) != null,
            onRemove = { onRemove(tile) }, onSave = { onSave(it, null) },
        )
        app != null -> ShortcutOptions(
            page = page,
            initial = Tile(
                cell, TileContent.Shortcut(app.component, app.label, showLabel = true),
                columns = region?.columns ?: 1, rows = region?.rows ?: 1,
            ),
            appName = app.label,
            alias = aliases[app.component.flattenToString()].orEmpty(),
            colors = colors,
            onClose = onClose,
            onSave = onSave,
            iconOptions = { AppIconOptions(app.component, app, app.label) },
        )
        widget != null || builtIn != null -> {
            val initial = remember(widget, builtIn, page, cell, region) {
                val content = builtIn ?: checkNotNull(widget).let {
                    TileContent.Widget(0, it.label, zeroPadding = false, provider = it.info.provider)
                }
                if (region != null) {
                    Tile(cell, content, region.columns, region.rows)
                } else if (content == TileContent.AllApps) {
                    Tile(cell, content)
                } else {
                    val rows = if (content == TileContent.ClockDate) 1 else 2
                    val candidate = Tile(cell, content, minOf(2, page.maxWidthAt(cell)), rows)
                    if (page.canPlace(candidate)) candidate else candidate.copy(rows = 1)
                }
            }
            WidgetOptions(
                page, initial, colors, noteFiles, onClose,
                canLaunchProvider = widget != null && widgets.providerApp(initial.content as TileContent.Widget) != null,
            ) { chosen ->
                if (widget == null) {
                    onSave(chosen, null)
                } else {
                    widgets.add(page.id, widget, chosen)
                    onClose()
                }
            }
        }
        picker == TileType.APP -> AppPicker(apps, aliases, appGrid, onClose) { chosen ->
            if (chosen.size == 1) {
                pickedApp = chosen.single()
            } else {
                val contents = chosen.map { TileContent.Shortcut(it.component, it.label, showLabel = true) }
                onBatch(Tile(cell, contents.first(), region?.columns ?: 1, region?.rows ?: 1), contents.drop(1))
            }
        }
        picker == TileType.WIDGET -> WidgetPicker(
            widgets, colors, onClose,
            onNote = { pickedBuiltIn = TileContent.StickyNote(UUID.randomUUID().toString()) },
            onClock = { pickedBuiltIn = TileContent.ClockDate },
            onAllApps = { pickedBuiltIn = TileContent.AllApps },
            onFolder = { pickedBuiltIn = TileContent.Folder("", emptyList()) },
            onWidget = { pickedWidget = it },
        )
        else -> AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.add_tile)) },
            text = {
                Column {
                    MenuAction(
                        stringResource(R.string.app_shortcut), stringResource(R.string.app_shortcut_description), opensPage = true,
                    ) { picker = TileType.APP }
                    MenuAction(
                        stringResource(R.string.widget), stringResource(R.string.widget_description), opensPage = true,
                    ) { picker = TileType.WIDGET }
                }
            },
            confirmButton = { CancelButton(onClose) },
        )
    }
}

private enum class TileType { APP, WIDGET }

@Composable
private fun ShortcutOptions(
    page: HomePage,
    initial: Tile,
    appName: String,
    alias: String,
    colors: HomeColors,
    onClose: () -> Unit,
    onRemove: (() -> Unit)? = null,
    onSave: (Tile, String) -> Unit,
    iconOptions: @Composable () -> Unit,
) {
    var tile by remember(initial) { mutableStateOf(initial) }
    val shortcut = tile.content as TileContent.Shortcut
    var name by remember(initial, alias) { mutableStateOf(alias) }
    var target by remember { mutableStateOf<ColorTarget?>(null) }
    target?.let { selected ->
        TileColorPicker(tile, colors, selected, onClose = { target = null }) {
            tile = it
            target = null
        }
        return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(alias.ifBlank { appName }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                NameField(name, appName, stringResource(R.string.app_alias), onChange = { name = it })
                TileSizeOptions(page, tile) { tile = it }
                ToggleOption(
                    stringResource(R.string.show_app_icon), shortcut.showIcon,
                    enabled = shortcut.showLabel || !shortcut.showIcon,
                ) { tile = tile.copy(content = shortcut.copy(showIcon = it)) }
                ToggleOption(
                    stringResource(R.string.show_app_label), shortcut.showLabel,
                    enabled = shortcut.showIcon || !shortcut.showLabel,
                ) { tile = tile.copy(content = shortcut.copy(showLabel = it)) }
                iconOptions()
                ColorOption(stringResource(R.string.tile_color), tile.backgroundColor ?: colors.tile) {
                    target = ColorTarget.TILE
                }
                AeroTileOption(tile) { tile = it }
                ColorOption(stringResource(R.string.tile_text_color), tile.textColor ?: colors.text) {
                    target = ColorTarget.TEXT
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(tile, name) }) {
                Text(stringResource(if (onRemove == null) R.string.add_tile_confirm else R.string.save_tile))
            }
        },
        dismissButton = { EditorActions(onClose, onRemove) },
    )
}

@Composable
private fun WidgetOptions(
    page: HomePage,
    initial: Tile,
    colors: HomeColors,
    noteFiles: NoteFiles,
    onClose: () -> Unit,
    onRemove: (() -> Unit)? = null,
    canLaunchProvider: Boolean = false,
    onSave: (Tile) -> Unit,
) {
    var tile by remember(initial) { mutableStateOf(initial) }
    val native = tile.content as? TileContent.Widget
    val note = tile.content as? TileContent.StickyNote
    var fileChoice by remember(initial) { mutableStateOf(note?.file?.let { NoteFileChoice(it) }) }
    var savingFile by remember(initial) { mutableStateOf(false) }
    var fileError by remember(initial) { mutableStateOf<NoteCreationError?>(null) }
    val scope = rememberCoroutineScope()
    val title = when (val content = tile.content) {
        is TileContent.Widget -> content.label
        is TileContent.StickyNote -> stringResource(R.string.sticky_note)
        TileContent.ClockDate -> stringResource(R.string.clock_date)
        TileContent.AllApps -> stringResource(R.string.all_apps)
        is TileContent.Shortcut -> content.label
        is TileContent.Folder -> content.name
    }
    var target by remember { mutableStateOf<ColorTarget?>(null) }
    target?.let { selected ->
        TileColorPicker(tile, colors, selected, onClose = { target = null }) {
            tile = it
            target = null
        }
        return
    }
    AlertDialog(
        onDismissRequest = { if (!savingFile) onClose() },
        title = { Text(title) },
        text = {
            if (savingFile) {
                Text(stringResource(R.string.note_creating_file))
                return@AlertDialog
            }
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TileSizeOptions(page, tile) { tile = it }
                if (native != null || tile.content == TileContent.ClockDate) {
                    WidgetPositionOptions(tile.widgetOffset) { tile = tile.copy(widgetOffset = it) }
                }
                if (note != null) {
                    NoteFileOptions(fileChoice) {
                        fileChoice = it
                        fileError = null
                    }
                    fileError?.let { Text(stringResource(it.message), color = MaterialTheme.colorScheme.error) }
                }
                if (native != null) {
                    ToggleOption(stringResource(R.string.zero_widget_padding), native.zeroPadding) {
                        tile = tile.copy(content = native.copy(zeroPadding = it))
                    }
                    if (canLaunchProvider || native.launchAppOnTap) {
                        ToggleOption(
                            stringResource(R.string.widget_tap_opens_app), native.launchAppOnTap,
                            enabled = canLaunchProvider || native.launchAppOnTap,
                        ) { tile = tile.copy(content = native.copy(launchAppOnTap = it)) }
                        Text(stringResource(R.string.widget_tap_opens_app_description), style = MaterialTheme.typography.bodySmall)
                    }
                }
                ColorOption(stringResource(R.string.tile_color), tile.backgroundColor ?: colors.tile) {
                    target = ColorTarget.TILE
                }
                AeroTileOption(tile) { tile = it }
                if (native == null) {
                    ColorOption(stringResource(R.string.tile_text_color), tile.textColor ?: colors.text) {
                        target = ColorTarget.TEXT
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !savingFile, onClick = {
                if (savingFile) return@TextButton
                val file = fileChoice
                if (note != null && file?.create == true) {
                    savingFile = true
                    fileError = null
                    scope.launch {
                        try {
                            val error = noteFiles.createForTile(page.id, tile, file.link, replace = onRemove != null)
                            if (error == null) onClose() else fileError = error
                        } finally {
                            savingFile = false
                        }
                    }
                } else {
                    onSave(if (note != null) tile.copy(content = note.copy(file = file?.link)) else tile)
                }
            }) {
                Text(stringResource(if (onRemove == null) R.string.add_tile_confirm else R.string.save_tile))
            }
        },
        dismissButton = { if (!savingFile) EditorActions(onClose, onRemove) },
    )
}

@Composable
private fun FolderOptions(
    page: HomePage,
    initial: Tile,
    apps: List<AppEntry>?,
    aliases: Map<String, String>,
    appGrid: Boolean,
    onClose: () -> Unit,
    onRemove: (() -> Unit)?,
    onSave: (Tile) -> Unit,
) {
    var tile by remember(initial) { mutableStateOf(initial) }
    val folder = tile.content as TileContent.Folder
    var chooseApps by remember { mutableStateOf(false) }
    var chooseIcon by remember { mutableStateOf(false) }
    var choosePreview by remember { mutableStateOf(false) }
    val defaultName = stringResource(R.string.folder)
    if (chooseApps) {
        AppPicker(
            apps, aliases, appGrid, onClose = { chooseApps = false },
            initialSelection = folder.apps.map(FolderApp::component),
        ) { chosen ->
            val unavailable = folder.apps.filter { member -> apps?.none { it.component == member.component } != false }
            tile = tile.copy(content = folder.copy(apps = chosen.map { FolderApp(it.component, it.label) } + unavailable))
            chooseApps = false
        }
    } else if (choosePreview) {
        AlertDialog(
            onDismissRequest = { choosePreview = false },
            title = { Text(stringResource(R.string.folder_preview)) },
            text = {
                Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                    for (option in FolderPreview.entries) {
                        RadioOption(stringResource(option.label), option == folder.preview) {
                            tile = tile.copy(content = folder.copy(preview = option))
                            choosePreview = false
                        }
                    }
                }
            },
            confirmButton = { CancelButton { choosePreview = false } },
        )
    } else {
        val canChooseIcon = folder.preview == FolderPreview.ICON_OR_LABEL
        val icon = if (canChooseIcon) rememberPackedIcon(folder.packedIcon) else null
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(defaultName) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    NameField(folder.name, defaultName, stringResource(R.string.folder_name)) {
                        tile = tile.copy(content = folder.copy(name = it))
                    }
                    TileSizeOptions(page, tile) { tile = it }
                    MenuAction(
                        stringResource(R.string.folder_preview), stringResource(folder.preview.label), opensPage = true,
                    ) { choosePreview = true }
                    if (canChooseIcon) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (icon != null) AppIcon(icon, folder.name, Modifier.size(36.dp))
                            TextButton(onClick = { chooseIcon = true }) {
                                Text(stringResource(R.string.choose_app_icon))
                            }
                        }
                        if (folder.packedIcon != null) {
                            TextButton(onClick = { tile = tile.copy(content = folder.copy(packedIcon = null)) }) {
                                Text(stringResource(R.string.restore_app_icon))
                            }
                        }
                    }
                    AeroTileOption(tile) { tile = it }
                    MenuAction(stringResource(R.string.choose_folder_apps), opensPage = true) { chooseApps = true }
                    for (member in folder.apps) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(aliases[member.component.flattenToString()] ?: member.label, Modifier.weight(1f))
                            TextButton(onClick = {
                                tile = tile.copy(content = folder.copy(apps = folder.apps - member))
                            }) { Text(stringResource(R.string.remove_tile)) }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSave(tile.copy(content = folder.copy(name = folder.name.trim().ifEmpty { defaultName })))
                }) { Text(stringResource(if (onRemove == null) R.string.add_tile_confirm else R.string.save_tile)) }
            },
            dismissButton = { EditorActions(onClose, onRemove) },
        )
        if (chooseIcon) IconOverridePicker(LocalAppearanceStore.current.iconPacks, onClose = { chooseIcon = false }) {
            tile = tile.copy(content = folder.copy(packedIcon = it.encode()))
            chooseIcon = false
        }
    }
}

@Composable
private fun TileSizeOptions(page: HomePage, tile: Tile, onChange: (Tile) -> Unit) {
    SizeControl(
        label = stringResource(R.string.widget_width),
        value = tile.columns.toString(),
        onDecrease = { onChange(tile.copy(columns = tile.columns - 1)) },
        onIncrease = { onChange(tile.copy(columns = tile.columns + 1)) },
        canDecrease = tile.columns > 1,
        canIncrease = page.canPlace(tile.copy(columns = tile.columns + 1)),
    )
    SizeControl(
        label = stringResource(R.string.widget_height),
        value = tile.rows.toString(),
        onDecrease = { onChange(tile.copy(rows = tile.rows - 1)) },
        onIncrease = { onChange(tile.copy(rows = tile.rows + 1)) },
        canDecrease = tile.rows > 1,
        canIncrease = page.canPlace(tile.copy(rows = tile.rows + 1)),
    )
}

@Composable
private fun WidgetPositionOptions(offset: IntOffset, onChange: (IntOffset) -> Unit) {
    SettingsHeading(stringResource(R.string.widget_position))
    Text(stringResource(R.string.widget_position_description), style = MaterialTheme.typography.bodySmall)
    WidgetOffsetControl(stringResource(R.string.widget_horizontal_offset), offset.x) {
        onChange(IntOffset(it, offset.y))
    }
    WidgetOffsetControl(stringResource(R.string.widget_vertical_offset), offset.y) {
        onChange(IntOffset(offset.x, it))
    }
    TextButton(enabled = offset != IntOffset.Zero, onClick = { onChange(IntOffset.Zero) }) {
        Text(stringResource(R.string.widget_reset_position))
    }
}

@Composable
private fun WidgetOffsetControl(label: String, offset: Int, onChange: (Int) -> Unit) {
    SizeControl(
        label = label,
        value = stringResource(R.string.widget_offset_dp, offset),
        onDecrease = { onChange(offset - 1) },
        onIncrease = { onChange(offset + 1) },
        canDecrease = offset > widgetOffsetRange.first,
        canIncrease = offset < widgetOffsetRange.last,
    )
}

@Composable
private fun TileColorPicker(
    tile: Tile,
    base: HomeColors,
    target: ColorTarget,
    onClose: () -> Unit,
    onSave: (Tile) -> Unit,
) {
    val isTile = target == ColorTarget.TILE
    ColorPicker(
        title = stringResource(if (isTile) R.string.tile_color else R.string.tile_text_color),
        current = if (isTile) tile.backgroundColor else tile.textColor,
        fallback = if (isTile) base.tile else base.text,
        resetLabel = stringResource(R.string.inherit_color),
        allowTransparent = isTile,
        textSurface = if (isTile) null else base.textContrastSurface(
            if (tile.backgroundColor == 0) LocalAppearanceStore.current.background.color else tile.backgroundColor,
        ),
        onClose = onClose,
        onSave = { onSave(if (isTile) tile.copy(backgroundColor = it) else tile.copy(textColor = it)) },
    )
}

@Composable
private fun SizeControl(
    label: String,
    value: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    canDecrease: Boolean,
    canIncrease: Boolean,
) {
    val decrease = stringResource(R.string.decrease_size, label)
    val increase = stringResource(R.string.increase_size, label)
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, Modifier.weight(1f))
        TextButton(
            onClick = onDecrease, enabled = canDecrease,
            modifier = Modifier.semantics { contentDescription = decrease },
        ) { Text("−") }
        Text(value)
        TextButton(
            onClick = onIncrease, enabled = canIncrease,
            modifier = Modifier.semantics { contentDescription = increase },
        ) { Text("+") }
    }
}

@Composable
internal fun ToggleOption(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun EditorActions(onClose: () -> Unit, onRemove: (() -> Unit)?) {
    Row {
        if (onRemove != null) {
            TextButton(onClick = onRemove) { Text(stringResource(R.string.remove_tile)) }
        }
        CancelButton(onClose)
    }
}

@Composable
internal fun CancelButton(onClose: () -> Unit) {
    TextButton(onClick = onClose) { Text(stringResource(android.R.string.cancel)) }
}
