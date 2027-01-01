package io.github.pslyman.stylerunner

import android.content.ComponentName
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import android.graphics.Rect
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal class DrawerPull {
    var offset by mutableFloatStateOf(0f)
    var dragging = false
    var settling: Job? = null
}

@Composable
internal fun AppDrawer(
    apps: List<AppEntry>?,
    hiddenApps: Set<String>,
    aliases: Map<String, String>,
    settings: DrawerSettings,
    visible: Boolean,
    ready: Boolean,
    pull: DrawerPull,
    onClose: () -> Unit,
    onSettings: () -> Unit,
    onCustomize: (AppEntry) -> Unit,
    onOpen: (AppEntry, String, Rect?) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    var searchFocused by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val hideKeyboard = remember(focusManager, keyboard) {
        {
            if (searchFocused) focusManager.clearFocus()
            keyboard?.hide()
        }
    }
    val keyboardOnScroll = remember(hideKeyboard) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f && searchFocused) hideKeyboard()
                return Offset.Zero
            }
        }
    }
    val search = query.trim()
    val visibleApps = remember(apps, hiddenApps) {
        if (hiddenApps.isEmpty()) apps else apps?.filterNot { it.component.flattenToString() in hiddenApps }
    }
    val searchApps = if (settings.searchHiddenApps && search.isNotEmpty()) apps else visibleApps
    val results = remember(searchApps, aliases, search) { searchApps?.matchingApps(aliases, search) }
    val (listState, gridState) = key(search) { rememberLazyListState() to rememberLazyGridState() }
    val scroll = if (settings.grid) gridState else listState
    val close by rememberUpdatedState(onClose)
    val dismiss: () -> Unit = remember(pull) { { if (!pull.dragging && pull.offset == 0f) close() } }
    val density = LocalDensity.current
    val pillDrag = Modifier.draggable(
        rememberDraggableState { delta -> pull.offset = (pull.offset + delta).coerceAtLeast(0f) },
        Orientation.Vertical,
        enabled = ready && !scroll.canScrollBackward,
        onDragStarted = {
            if (searchFocused) hideKeyboard()
            pull.settling?.cancel()
            pull.dragging = true
        },
        onDragStopped = { velocity ->
            pull.dragging = false
            if (with(density) { pull.offset >= 64.dp.toPx() ||
                    (pull.offset >= 24.dp.toPx() && velocity >= 800.dp.toPx()) }
            ) close()
            else pull.settling = launch {
                animate(pull.offset, 0f, animationSpec = tween(140)) { value, _ -> pull.offset = value }
            }
        },
    )
    val openFirst = {
        if (search.isNotEmpty()) results?.firstOrNull()?.let {
            hideKeyboard()
            onOpen(it, it.displayName(aliases), null)
        }
        Unit
    }
    LaunchedEffect(visible, settings.autoKeyboard) {
        if (visible && settings.autoKeyboard) {
            focus.requestFocus()
            keyboard?.show()
        }
    }

    val drawerSwipe = if (ready) Modifier.verticalEdgeSwipes(scroll, onDown = dismiss) else Modifier
    Column(Modifier.fillMaxSize().then(drawerSwipe)) {
        Box(Modifier.fillMaxWidth().height(28.dp).then(pillDrag), contentAlignment = Alignment.Center) {
            if (!scroll.canScrollBackward) {
                Box(
                    Modifier.size(width = 36.dp, height = 4.dp)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant, RoundedCornerShape(percent = 50)),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onClose) { Text(stringResource(R.string.home)) }
            OutlinedButton(onClick = onSettings, enabled = ready) { Text(stringResource(R.string.settings)) }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                .onFocusChanged { searchFocused = it.isFocused }
                .focusRequester(focus)
                .onPreviewKeyEvent {
                    if (it.key == Key.Enter || it.key == Key.NumPadEnter) {
                        if (it.type == KeyEventType.KeyUp) openFirst()
                        true
                    } else false
                },
            label = { Text(stringResource(R.string.search_apps)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { openFirst() }),
            singleLine = true,
        )
        Text(
            stringResource(R.string.apps_title),
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        CompositionLocalProvider(LocalUseCustomAppIcons provides LocalAppearanceStore.current.iconPackScope.includesAllApps) {
            AppCollection(
                results, aliases, settings.grid, Modifier.weight(1f).nestedScroll(keyboardOnScroll),
                emptyMessage = if (search.isEmpty()) R.string.no_apps else R.string.no_search_results,
                listState = listState,
                gridState = gridState,
                showListIcons = settings.listIcons,
                onCustomize = onCustomize,
                onChoose = { entry, bounds ->
                    hideKeyboard()
                    onOpen(entry, entry.displayName(aliases), bounds)
                },
            )
        }
    }
}

private fun List<AppEntry>.matchingApps(aliases: Map<String, String>, search: String): List<AppEntry> {
    if (search.isEmpty()) return this
    val prefixes = mutableListOf<AppEntry>()
    val otherMatches = mutableListOf<AppEntry>()
    for (entry in this) {
        val name = entry.displayName(aliases)
        when {
            name.startsWith(search, ignoreCase = true) -> prefixes.add(entry)
            name.contains(search, ignoreCase = true) || entry.label.contains(search, ignoreCase = true) -> otherMatches.add(entry)
        }
    }
    prefixes.addAll(otherMatches)
    return prefixes
}

@Composable
internal fun FolderContents(
    folder: TileContent.Folder,
    entries: Map<ComponentName, AppEntry>,
    aliases: Map<String, String>,
    onClose: () -> Unit,
    onOpen: (AppEntry, String, Rect) -> Unit,
) {
    val columns = folder.apps.size.coerceIn(2, 5)
    val useCustomIcons = LocalAppearanceStore.current.iconPackScope.includesFolderApps
    Column(Modifier.width((columns * 76).dp + 24.dp).padding(12.dp)) {
        Text(
            folder.name, Modifier.padding(4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (folder.apps.isEmpty()) {
            Text(stringResource(R.string.empty_folder), Modifier.padding(4.dp))
        } else {
            LazyVerticalGrid(
                GridCells.Adaptive(72.dp),
                Modifier.weight(1f, fill = false).heightIn(max = 336.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(folder.apps, key = { it.component.flattenToString() }) { member ->
                    val entry = entries[member.component]
                    val label = aliases[member.component.flattenToString()] ?: entry?.label ?: member.label
                    if (entry != null) {
                        CompositionLocalProvider(LocalUseCustomAppIcons provides useCustomIcons) {
                            AppChoice(entry, label, true, null, null) { _, bounds -> onOpen(entry, label, bounds) }
                        }
                    } else {
                        Box(Modifier.heightIn(min = 96.dp).padding(6.dp), contentAlignment = Alignment.Center) {
                            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        TextButton(onClick = onClose, Modifier.align(Alignment.End)) { Text(stringResource(R.string.done)) }
    }
}

@Composable
internal fun AppPicker(
    apps: List<AppEntry>?,
    aliases: Map<String, String>,
    initialGrid: Boolean,
    onClose: () -> Unit,
    multiple: Boolean = true,
    initialSelection: List<ComponentName>? = null,
    onChoose: (List<AppEntry>) -> Unit,
) {
    var grid by remember { mutableStateOf(initialGrid) }
    var chosen by remember { mutableStateOf(initialSelection.orEmpty()) }
    val entries = remember(apps) { apps.orEmpty().associateBy(AppEntry::component) }
    val available = chosen.mapNotNull(entries::get)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.pick_app)) },
        text = {
            Column {
                ToggleOption(stringResource(R.string.app_icon_grid), grid) { grid = it }
                AppCollection(
                    apps, aliases, grid, Modifier.fillMaxWidth().heightIn(max = 330.dp),
                    chosen = chosen.toSet(),
                    showListIcons = true,
                    onChoose = { entry, _ ->
                        if (multiple) {
                            chosen = if (entry.component in chosen) chosen - entry.component else chosen + entry.component
                        } else onChoose(listOf(entry))
                    },
                )
            }
        },
        confirmButton = {
            if (multiple) TextButton(
                enabled = available.isNotEmpty() || (initialSelection != null && apps != null),
                onClick = { onChoose(available) },
            ) {
                Text(
                    if (initialSelection != null) stringResource(R.string.done)
                    else if (available.size <= 1) stringResource(R.string.next)
                    else pluralStringResource(R.plurals.add_apps, available.size, available.size),
                )
            }
        },
        dismissButton = { CancelButton(onClose) },
    )
}

@Composable
private fun AppCollection(
    apps: List<AppEntry>?,
    aliases: Map<String, String>,
    grid: Boolean,
    modifier: Modifier,
    emptyMessage: Int = R.string.no_apps,
    listState: LazyListState? = null,
    gridState: LazyGridState? = null,
    chosen: Set<ComponentName>? = null,
    showListIcons: Boolean = false,
    onCustomize: ((AppEntry) -> Unit)? = null,
    onChoose: (AppEntry, Rect) -> Unit,
) {
    if (apps.isNullOrEmpty()) {
        Box(modifier.padding(16.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(if (apps == null) R.string.loading_apps else emptyMessage))
        }
    } else if (grid) {
        LazyVerticalGrid(
            GridCells.Adaptive(76.dp), modifier, state = gridState ?: rememberLazyGridState(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(apps, key = { it.component.flattenToString() }) { entry ->
                AppChoice(entry, entry.displayName(aliases), true, chosen, onCustomize, onChoose = onChoose)
            }
        }
    } else {
        LazyColumn(modifier, state = listState ?: rememberLazyListState()) {
            items(apps, key = { it.component.flattenToString() }) { entry ->
                AppChoice(
                    entry, entry.displayName(aliases), false, chosen, onCustomize,
                    showListIcon = showListIcons, onChoose = onChoose,
                )
            }
        }
    }
}

@Composable
private fun AppChoice(
    entry: AppEntry,
    label: String,
    grid: Boolean,
    chosen: Set<ComponentName>?,
    onCustomize: ((AppEntry) -> Unit)?,
    showListIcon: Boolean = false,
    onChoose: (AppEntry, Rect) -> Unit,
) {
    val bounds = remember { Rect() }
    val selected = chosen?.contains(entry.component)
    val customizeLabel = stringResource(R.string.customize_app)
    val labelScale = LocalAppearanceStore.current.fontSizes.appLabels
    val modifier = Modifier.fillMaxWidth().screenBounds(bounds)
        .background(if (selected == true) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
        .semantics { if (selected != null) this.selected = selected }
        .combinedClickable(
            role = Role.Button,
            onLongClickLabel = if (onCustomize != null) customizeLabel else null,
            onLongClick = onCustomize?.let { { it(entry) } },
            onClick = { onChoose(entry, bounds) },
        )
    if (grid) {
        Column(
            modifier.heightIn(min = 96.dp).padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AppIcon(entry, label, Modifier.size(48.dp))
            Text(
                label, Modifier.fillMaxWidth(),
                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium.scaledBy(labelScale),
            )
        }
    } else if (showListIcon) {
        Row(
            modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIcon(entry, label, Modifier.size(28.dp))
            Text(label, style = MaterialTheme.typography.titleMedium.scaledBy(labelScale))
        }
    } else {
        Text(label, modifier.padding(horizontal = 16.dp, vertical = 14.dp), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun rememberAppIcon(entry: AppEntry?, component: ComponentName? = entry?.component): Drawable? {
    val store = LocalAppearanceStore.current
    val useCustomIcons = LocalUseCustomAppIcons.current
    val pack = if (useCustomIcons) LocalIconPack.current else null
    val resources = LocalResources.current
    val componentKey = component?.flattenToString()
    val legacy = if (useCustomIcons) store.customIcons[componentKey] else null
    val override = if (useCustomIcons) store.packedIcons[componentKey]?.let(PackedIcon::decode) else null
    val icon by key(useCustomIcons) {
        produceState<Drawable?>(null, entry, component, legacy, override, pack, resources) {
            value = withContext(Dispatchers.IO) {
                override?.let { store.iconPacks.getIcon(it) }
                    ?: legacy?.let { store.images.loadMaskedIcon(it, resources) }
                    ?: component?.let { pack?.getIcon(it) }
                    ?: entry?.activity?.getIcon(0)
            }
        }
    }
    return icon
}

@Composable
internal fun AppIcon(entry: AppEntry?, label: String, modifier: Modifier) {
    AppIcon(rememberAppIcon(entry), label, modifier)
}

@Composable
internal fun AppIcon(icon: Drawable?, label: String, modifier: Modifier, color: Color = Color.Unspecified) {
    if (icon != null) {
        Canvas(modifier) {
            if (size.isEmpty()) return@Canvas
            val intrinsicWidth = icon.intrinsicWidth.takeIf { it > 0 }?.toFloat() ?: size.width
            val intrinsicHeight = icon.intrinsicHeight.takeIf { it > 0 }?.toFloat() ?: size.height
            val scale = minOf(size.width / intrinsicWidth, size.height / intrinsicHeight)
            val left = (size.width - intrinsicWidth * scale) / 2f
            val top = (size.height - intrinsicHeight * scale) / 2f
            icon.setBounds(
                left.roundToInt(), top.roundToInt(),
                (size.width - left).roundToInt(), (size.height - top).roundToInt(),
            )
            drawIntoCanvas { icon.draw(it.nativeCanvas) }
        }
    } else {
        Box(modifier, contentAlignment = Alignment.Center) { Text(label.take(1), color = color) }
    }
}

private fun AppEntry.displayName(aliases: Map<String, String>) = aliases[component.flattenToString()] ?: label
