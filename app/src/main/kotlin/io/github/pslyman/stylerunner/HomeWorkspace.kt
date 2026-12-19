package io.github.pslyman.stylerunner

import android.content.ComponentName
import android.graphics.Rect
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.Collator
import kotlin.math.abs

private val homeColors = darkColorScheme(
    primary = Color(0xFF75E2D0),
    background = Color(0xFF0E1012),
    surface = Color(0xFF171B1E),
    surfaceVariant = Color(0xFF242B30),
)

private val pageSnap = tween<Float>(300, easing = FastOutSlowInEasing)

@Composable
internal fun HomeWorkspace(
    store: HomeStore,
    widgets: HomeWidgets,
    apps: List<AppEntry>?,
    canSetHome: Boolean,
    homeRequests: Int,
    onSetHome: () -> Unit,
    onOpenApp: (ComponentName, String, Rect?) -> Unit,
) {
    val pages = store.pages
    val aliases = store.aliases
    val colors = store.colors
    val pager = rememberPagerState(initialPage = pages.indexOfFirst { it.id == START_PAGE_ID }.coerceAtLeast(0)) {
        store.pages.size
    }
    val pageStates = rememberSaveableStateHolder()
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var editing by rememberSaveable { mutableStateOf(false) }
    var panel by remember { mutableStateOf<TilePanelRequest?>(null) }
    var panelVisible by remember { mutableStateOf(false) }
    val closePanel = {
        if (panel != null) {
            focus.clearFocus()
            keyboard?.hide()
            panelVisible = false
        }
    }
    var measuredRows by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var rowsPageId by remember { mutableStateOf<String?>(null) }
    var showEditMenu by remember { mutableStateOf(false) }
    var showColumns by remember { mutableStateOf(false) }
    var showAppearance by remember { mutableStateOf(false) }
    var screenToEdit by remember { mutableStateOf<HomePage?>(null) }
    var appToRename by remember { mutableStateOf<AppEntry?>(null) }
    var tileEdit by remember { mutableStateOf<TileEdit?>(null) }
    val entries = remember(apps) { apps.orEmpty().associateBy(AppEntry::component) }
    val orderedApps = remember(apps, aliases) {
        if (aliases.isEmpty()) apps else apps?.sortedWith(
            compareBy<AppEntry, String>(Collator.getInstance()) {
                aliases[it.component.flattenToString()] ?: it.label
            }.thenBy { it.component.flattenToString() },
        )
    }

    LaunchedEffect(homeRequests) {
        if (homeRequests > 0) closePanel()
    }

    BackHandler(enabled = panel != null || editing) {
        if (panel != null) closePanel() else editing = false
    }

    MaterialTheme(colorScheme = homeColors) {
        Surface(color = MaterialTheme.colorScheme.background, contentColor = Color(colors.text)) {
            Box(Modifier.fillMaxSize()) {
                val accessibility = if (panel != null) Modifier.clearAndSetSemantics { hideFromAccessibility() }
                else Modifier
                Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).then(accessibility)) {
                    if (editing || canSetHome) {
                        TextButton(
                            onClick = { if (editing) editing = false else onSetHome() },
                            modifier = Modifier.padding(horizontal = 12.dp),
                        ) {
                            Text(stringResource(if (editing) R.string.done else R.string.set_default_home))
                        }
                    }
                    if (editing) {
                        val page = pages[pager.currentPage.coerceIn(pages.indices)]
                        val insert: (Int) -> Unit = { shift ->
                            val index = pages.indexOf(page) + shift
                            store.insertPage(index)
                            pager.requestScrollToPage(index)
                        }
                        EditToolbar(
                            columns = page.columns,
                            onColumns = { showColumns = true },
                            onScreen = { screenToEdit = page },
                            onColors = { showAppearance = true },
                            onLeft = { insert(if (direction == 1) 0 else 1) },
                            onRight = { insert(if (direction == 1) 1 else 0) },
                        )
                    }
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.weight(1f),
                        userScrollEnabled = panel == null,
                        key = { store.pages.getOrNull(it)?.id ?: it },
                        flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = pageSnap),
                    ) { index ->
                        val page = store.pages.getOrNull(index) ?: return@HorizontalPager
                        pageStates.SaveableStateProvider(page.id) {
                            Column(Modifier.fillMaxSize()) {
                                PageHeading(
                                    title = page.name ?: defaultScreenName(page),
                                    modifier = Modifier.graphicsLayer {
                                        val offset = pager.getOffsetDistanceInPages(index).coerceIn(-1f, 1f)
                                        translationX = -direction * offset * size.width * 0.25f
                                        alpha = 1f - abs(offset)
                                    },
                                )
                                HomeGrid(
                                    page = page,
                                    entries = entries,
                                    aliases = aliases,
                                    colors = colors,
                                    store = store,
                                    widgets = widgets,
                                    editing = editing,
                                    onEmptyLongPress = { showEditMenu = true },
                                    onAdd = { tileEdit = TileEdit(page.id, it) },
                                    onAddRegion = { region ->
                                        if (page.canPlace(region)) {
                                            tileEdit = TileEdit(page.id, region.cell, region = region)
                                        } else {
                                            Toast.makeText(context, R.string.tile_does_not_fit, Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    onRowsMeasured = { count ->
                                        if (index == pager.settledPage) measuredRows = page.id to count
                                    },
                                    onMove = { from, to -> store.moveTile(page.id, from, to) },
                                    onEdit = { tileEdit = TileEdit(page.id, it.cell, it) },
                                    onOpenApp = onOpenApp,
                                    onOpenPanel = { request ->
                                        if (panel == null) {
                                            if (request.content == TileContent.AllApps) {
                                                focus.clearFocus()
                                                keyboard?.hide()
                                            }
                                            panel = request
                                            panelVisible = true
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                panel?.let { request ->
                    if (request.content == TileContent.AllApps) {
                        TilePanel(request, panelVisible, onClosed = { panel = null }) { ready ->
                            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                                AppDrawer(
                                    orderedApps, aliases, store.drawerSettings, ready,
                                    onSettings = store::updateDrawerSettings,
                                    onClose = closePanel,
                                    onRename = { appToRename = it },
                                    onOpen = { entry, label, bounds -> onOpenApp(entry.component, label, bounds) },
                                )
                            }
                        }
                    } else {
                        NotePanel(request, store, panelVisible, closePanel, onClosed = { panel = null })
                    }
                }
            }
        }

        if (showEditMenu) {
            AlertDialog(
                onDismissRequest = { showEditMenu = false },
                title = { Text(stringResource(R.string.home)) },
                text = {
                    ToggleOption(stringResource(R.string.edit_home), editing) { enabled ->
                        editing = enabled
                        showEditMenu = false
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showEditMenu = false }) { Text(stringResource(android.R.string.cancel)) }
                },
            )
        }

        if (showColumns) {
            val page = pages[pager.currentPage.coerceIn(pages.indices)]
            ColumnPicker(page, onClose = { showColumns = false }) { updated ->
                store.update(updated)
                showColumns = false
            }
        }

        if (showAppearance) {
            AppearanceEditor(colors, onClose = { showAppearance = false }, onSave = store::updateColors)
        }

        screenToEdit?.let { page ->
            ScreenEditor(
                page = page,
                onClose = { screenToEdit = null },
                onRows = {
                    rowsPageId = page.id
                    screenToEdit = null
                },
                onRename = { name ->
                    store.pages.find { it.id == page.id }?.let { latest ->
                        store.update(latest.copy(name = name.trim().takeIf { it.isNotEmpty() }))
                    }
                    screenToEdit = null
                },
                onRemove = {
                    val index = store.pages.indexOfFirst { it.id == page.id }
                    val start = store.pages.indexOfFirst { it.id == START_PAGE_ID }
                    store.removePage(page.id)?.let { removed ->
                        pager.requestScrollToPage(if (index > start) index - 1 else index)
                        pageStates.removeState(page.id)
                        removed.tiles.forEach {
                            (it.content as? TileContent.Widget)?.let { widget -> widgets.remove(widget.widgetId) }
                        }
                    }
                    screenToEdit = null
                },
            )
        }

        pages.find { it.id == rowsPageId }?.let { page ->
            val count = page.rowCount ?: measuredRows?.takeIf { it.first == page.id }?.second
                ?: maxOf(1, page.occupiedRows + 1)
            RowEditor(
                page, count,
                onClose = { rowsPageId = null },
                onAdd = { store.update(page.copy(rowCount = count + 1)) },
                onRemove = { row ->
                    store.removeRow(page.id, row, count).forEach {
                        (it.content as? TileContent.Widget)?.let { widget -> widgets.remove(widget.widgetId) }
                    }
                },
            )
        }

        appToRename?.let { entry ->
            var name by remember(entry.component) { mutableStateOf(aliases[entry.component.flattenToString()].orEmpty()) }
            AlertDialog(
                onDismissRequest = { appToRename = null },
                title = { Text(stringResource(R.string.rename_app)) },
                text = {
                    NameField(name, entry.label, stringResource(R.string.app_alias), onChange = { name = it })
                },
                confirmButton = {
                    TextButton(onClick = {
                        store.setAlias(entry.component, name)
                        appToRename = null
                    }) { Text(stringResource(R.string.save_tile)) }
                },
                dismissButton = { CancelButton { appToRename = null } },
            )
        }

        val edit = tileEdit
        val page = pages.find { it.id == edit?.pageId }
        if (edit != null && page != null) {
            TileEditor(
                page = page,
                cell = edit.cell,
                region = edit.region,
                tile = edit.tile,
                apps = orderedApps,
                aliases = aliases,
                appGrid = store.drawerSettings.grid,
                colors = colors,
                widgets = widgets,
                onClose = { tileEdit = null },
                onSave = { tile, alias ->
                    if (store.putTile(page.id, tile, replace = edit.tile != null, alias = alias)) {
                        tileEdit = null
                    } else {
                        Toast.makeText(context, R.string.tile_does_not_fit, Toast.LENGTH_SHORT).show()
                    }
                },
                onBatch = { first, rest ->
                    if (store.putTiles(page.id, first, rest)) tileEdit = null
                    else Toast.makeText(context, R.string.batch_does_not_fit, Toast.LENGTH_SHORT).show()
                },
                onRemove = { tile ->
                    store.removeTile(page.id, tile)
                    (tile.content as? TileContent.Widget)?.let { widgets.remove(it.widgetId) }
                    tileEdit = null
                },
            )
        }
    }
}

private data class TileEdit(
    val pageId: String,
    val cell: Cell,
    val tile: Tile? = null,
    val region: GridRegion? = null,
)

@Composable
private fun EditToolbar(
    columns: Int,
    onColumns: () -> Unit,
    onScreen: () -> Unit,
    onColors: () -> Unit,
    onLeft: () -> Unit,
    onRight: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onScreen) { Text(stringResource(R.string.screen_settings)) }
            TextButton(onClick = onColumns) { Text(pluralStringResource(R.plurals.grid_columns, columns, columns)) }
            TextButton(onClick = onColors) { Text(stringResource(R.string.appearance)) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onLeft) { Text(stringResource(R.string.add_screen_left)) }
            TextButton(onClick = onRight) { Text(stringResource(R.string.add_screen_right)) }
        }
    }
}

@Composable
private fun defaultScreenName(page: HomePage) = if (page.id == START_PAGE_ID) {
    stringResource(R.string.start_page)
} else {
    stringResource(R.string.screen_number, page.number)
}

@Composable
private fun ScreenEditor(
    page: HomePage, onClose: () -> Unit, onRows: () -> Unit, onRename: (String) -> Unit, onRemove: () -> Unit,
) {
    var name by remember(page.id) { mutableStateOf(page.name.orEmpty()) }
    var confirmRemove by remember(page.id) { mutableStateOf(false) }
    val defaultName = defaultScreenName(page)
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.remove_screen)) },
            text = { Text(stringResource(R.string.remove_screen_confirmation, page.name ?: defaultName)) },
            confirmButton = {
                TextButton(onClick = onRemove) { Text(stringResource(R.string.remove_screen)) }
            },
            dismissButton = { CancelButton { confirmRemove = false } },
        )
    } else {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.screen_settings)) },
            text = {
                Column {
                    NameField(name, defaultName, stringResource(R.string.screen_name), onChange = { name = it })
                    TextButton(onClick = onRows) { Text(stringResource(R.string.manage_rows)) }
                }
            },
            confirmButton = {
                TextButton(onClick = { onRename(name) }) { Text(stringResource(R.string.save_tile)) }
            },
            dismissButton = {
                Row {
                    if (page.id != START_PAGE_ID) {
                        TextButton(onClick = { confirmRemove = true }) { Text(stringResource(R.string.remove_screen)) }
                    }
                    CancelButton(onClose)
                }
            },
        )
    }
}

@Composable
private fun RowEditor(page: HomePage, count: Int, onClose: () -> Unit, onAdd: () -> Unit, onRemove: (Int) -> Unit) {
    var removing by remember { mutableStateOf<Int?>(null) }
    val row = removing
    if (row != null) {
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.remove_row, row + 1)) },
            text = { Text(stringResource(R.string.remove_row_warning)) },
            confirmButton = {
                TextButton(onClick = { onRemove(row); removing = null }) {
                    Text(stringResource(R.string.remove_tile))
                }
            },
            dismissButton = { CancelButton { removing = null } },
        )
    } else {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.manage_rows)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 290.dp)) {
                    items(count) { index ->
                        TextButton(
                            enabled = count > 1,
                            onClick = {
                                if (page.tiles.any { index in it.cell.row until it.bottom }) removing = index
                                else onRemove(index)
                            },
                        ) { Text(stringResource(R.string.remove_row, index + 1)) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onAdd) { Text(stringResource(R.string.add_row)) } },
            dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
        )
    }
}

@Composable
internal fun NameField(value: String, default: String, label: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = { Text(default) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
}

@Composable
private fun PageHeading(title: String, modifier: Modifier = Modifier) {
    Text(
        title,
        modifier.fillMaxWidth().semantics { heading() }.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
        fontSize = 50.sp,
        lineHeight = 56.sp,
        fontWeight = FontWeight.Light,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
