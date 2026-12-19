package io.github.pslyman.stylerunner

import android.content.ComponentName
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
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
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun AppDrawer(
    apps: List<AppEntry>?,
    aliases: Map<String, String>,
    settings: DrawerSettings,
    ready: Boolean,
    onSettings: (DrawerSettings) -> Unit,
    onClose: () -> Unit,
    onRename: (AppEntry) -> Unit,
    onOpen: (AppEntry, String, Rect?) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var showOptions by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val search = query.trim()
    val results = remember(apps, aliases, search) {
        apps?.filter { search.isEmpty() || it.displayName(aliases).contains(search, true) || it.label.contains(search, true) }
            ?.sortedBy { search.isNotEmpty() && !it.displayName(aliases).startsWith(search, true) }
    }
    val openFirst = {
        if (search.isNotEmpty()) results?.firstOrNull()?.let {
            focusManager.clearFocus()
            keyboard?.hide()
            onOpen(it, it.displayName(aliases), null)
        }
        Unit
    }
    LaunchedEffect(ready, settings.autoKeyboard) {
        if (ready && settings.autoKeyboard) {
            focus.requestFocus()
            keyboard?.show()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onClose) { Text(stringResource(R.string.home)) }
            TextButton(onClick = { showOptions = true }) { Text(stringResource(R.string.drawer_options)) }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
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
        key(search) {
            AppCollection(
                results, aliases, settings.grid, Modifier.weight(1f),
                emptyMessage = if (search.isEmpty()) R.string.no_apps else R.string.no_search_results,
                onRename = onRename,
                onChoose = { entry, bounds ->
                    focusManager.clearFocus()
                    keyboard?.hide()
                    onOpen(entry, entry.displayName(aliases), bounds)
                },
            )
        }
    }
    if (showOptions) {
        AlertDialog(
            onDismissRequest = { showOptions = false },
            title = { Text(stringResource(R.string.drawer_options)) },
            text = {
                Column {
                    ToggleOption(stringResource(R.string.app_icon_grid), settings.grid) {
                        onSettings(settings.copy(grid = it))
                    }
                    ToggleOption(stringResource(R.string.auto_keyboard), settings.autoKeyboard) {
                        onSettings(settings.copy(autoKeyboard = it))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showOptions = false }) { Text(stringResource(R.string.done)) } },
        )
    }
}

@Composable
internal fun AppPicker(
    apps: List<AppEntry>?,
    aliases: Map<String, String>,
    initialGrid: Boolean,
    onClose: () -> Unit,
    onChoose: (List<AppEntry>) -> Unit,
) {
    var grid by remember { mutableStateOf(initialGrid) }
    var chosen by remember { mutableStateOf<List<ComponentName>>(emptyList()) }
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
                    onChoose = { entry, _ ->
                        chosen = if (entry.component in chosen) chosen - entry.component else chosen + entry.component
                    },
                )
            }
        },
        confirmButton = {
            TextButton(enabled = available.isNotEmpty(), onClick = { onChoose(available) }) {
                Text(
                    if (available.size <= 1) stringResource(R.string.next)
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
    chosen: Set<ComponentName>? = null,
    onRename: ((AppEntry) -> Unit)? = null,
    onChoose: (AppEntry, Rect) -> Unit,
) {
    if (apps.isNullOrEmpty()) {
        Box(modifier.padding(16.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(if (apps == null) R.string.loading_apps else emptyMessage))
        }
    } else if (grid) {
        LazyVerticalGrid(GridCells.Adaptive(76.dp), modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(apps, key = { it.component.flattenToString() }) { entry ->
                AppChoice(entry, entry.displayName(aliases), true, chosen, onRename, onChoose)
            }
        }
    } else {
        LazyColumn(modifier) {
            items(apps, key = { it.component.flattenToString() }) { entry ->
                AppChoice(entry, entry.displayName(aliases), false, chosen, onRename, onChoose)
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
    onRename: ((AppEntry) -> Unit)?,
    onChoose: (AppEntry, Rect) -> Unit,
) {
    val bounds = remember { Rect() }
    val selected = chosen?.contains(entry.component)
    val renameLabel = stringResource(R.string.rename_app)
    val modifier = Modifier.fillMaxWidth().screenBounds(bounds)
        .background(if (selected == true) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
        .semantics { if (selected != null) this.selected = selected }
        .combinedClickable(
            role = Role.Button,
            onLongClickLabel = if (onRename != null) renameLabel else null,
            onLongClick = onRename?.let { { it(entry) } },
            onClick = { onChoose(entry, bounds) },
        )
    if (grid) {
        Column(
            modifier.heightIn(min = 92.dp).padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            AppIcon(entry, label, Modifier.size(36.dp))
            Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium)
        }
    } else {
        Text(label, modifier.padding(horizontal = 16.dp, vertical = 14.dp), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun AppIcon(entry: AppEntry?, label: String, modifier: Modifier, color: Color = Color.Unspecified) {
    val icon by produceState<Drawable?>(null, entry) {
        value = withContext(Dispatchers.IO) { entry?.activity?.getIcon(0) }
    }
    val drawable = icon
    if (drawable != null) {
        AndroidView(factory = { ImageView(it) }, modifier = modifier, update = { it.setImageDrawable(drawable) })
    } else {
        Box(modifier, contentAlignment = Alignment.Center) { Text(label.take(1), color = color) }
    }
}

private fun AppEntry.displayName(aliases: Map<String, String>) = aliases[component.flattenToString()] ?: label
