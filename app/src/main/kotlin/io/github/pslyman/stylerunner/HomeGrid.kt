package io.github.pslyman.stylerunner

import android.content.ComponentName
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.floor
import kotlin.math.roundToInt

@Composable
internal fun HomeGrid(
    page: HomePage,
    entries: Map<ComponentName, AppEntry>,
    aliases: Map<String, String>,
    colors: HomeColors,
    store: HomeStore,
    widgets: HomeWidgets,
    editing: Boolean,
    onEmptyLongPress: () -> Unit,
    onAdd: (Cell) -> Unit,
    onAddRegion: (GridRegion) -> Unit,
    onRowsMeasured: (Int) -> Unit,
    onMove: (Cell, Cell) -> Unit,
    onEdit: (Tile) -> Unit,
    onOpenApp: (ComponentName, String, Rect?) -> Unit,
    onOpenPanel: (TilePanelRequest) -> Unit,
) {
    val gap = 4.dp
    val blankSpace = Modifier.pointerInput(onEmptyLongPress) {
        detectTapGestures(onLongPress = { onEmptyLongPress() })
    }
    val margin = 16.dp
    val direction = LocalLayoutDirection.current
    val regionSelected by rememberUpdatedState(onAddRegion)
    val moveTile by rememberUpdatedState(onMove)
    var selection by remember(page.id, page.columns, editing) { mutableStateOf<GridRegion?>(null) }
    var moving by remember(page.id, page.columns, editing) { mutableStateOf<TileMove?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cellSize = ((maxWidth - margin * 2 - gap * (page.columns - 1)) / page.columns)
            .coerceAtLeast(1.dp)
        val pitch = cellSize + gap
        val rowCount = page.rowCount ?: if (editing) {
            maxOf(page.occupiedRows + 1, (maxHeight / pitch).toInt())
        } else page.occupiedRows
        if (editing) SideEffect { onRowsMeasured(rowCount) }
        val groups = remember(page.tiles, rowCount) { rowGroups(page.tiles, rowCount) }
        val fillerHeight = (maxHeight - pitch * rowCount).coerceAtLeast(0.dp)
        val selectionColor = if (selection?.let { page.canPlace(it) } == false) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(groups, key = { it.rows.first }) { group ->
                Box(Modifier.fillMaxWidth().height(pitch * group.rows.count())) {
                    Box(Modifier.fillMaxSize().then(blankSpace))
                    if (editing) {
                        for (row in group.rows) {
                            for (column in 0 until page.columns) {
                                if (group.tiles.none { it.covers(column, row) }) {
                                    val cell = Cell(column, row)
                                    AddCell(
                                        cell,
                                        Modifier.offset(margin + pitch * column, pitch * (row - group.rows.first))
                                            .size(cellSize)
                                            .gridDrag(cell, pitch, direction, page.columns, rowCount,
                                                onStart = { selection = GridRegion(cell) },
                                                onChange = { selection = GridRegion.between(cell, it) },
                                                onFinish = { dropped ->
                                                    val region = selection
                                                    selection = null
                                                    if (dropped && region != null) regionSelected(region)
                                                },
                                            ),
                                        color = selectionColor.takeIf { selection?.covers(column, row) == true },
                                        onAdd,
                                    )
                                }
                            }
                        }
                    }
                    for (tile in group.tiles) {
                        key(tile.cell) {
                            val drag = if (editing) Modifier.gridDrag(
                                tile.cell, pitch, direction, page.columns, rowCount, relative = true,
                                onStart = { moving = TileMove(tile, tile.cell) },
                                onChange = { moving = TileMove(tile, it) },
                                onFinish = { dropped ->
                                    val move = moving
                                    moving = null
                                    if (dropped && move != null && move.destination != tile.cell &&
                                        move.destination.row + tile.rows <= rowCount
                                    ) {
                                        moveTile(tile.cell, move.destination)
                                    }
                                },
                            ) else Modifier
                            val surface = colors.surfaceFor(tile, page, pitch, gap, direction)
                            val modifier = Modifier
                                .offset(margin + pitch * tile.cell.column, pitch * (tile.cell.row - group.rows.first))
                                .size(pitch * tile.columns - gap, pitch * tile.rows - gap)
                                .then(drag)
                                .alpha(if (moving?.tile?.cell == tile.cell) 0.45f else 1f)
                                .clipToBounds()
                                .then(surface.fill)
                            when (val item = tile.content) {
                                is TileContent.Shortcut -> {
                                    val entry = entries[item.component]
                                    val label = aliases[item.component.flattenToString()] ?: entry?.label ?: item.label
                                    ShortcutTile(
                                        item, entry, label, Color(tile.textColor ?: colors.text), editing, modifier,
                                        onEdit = { onEdit(tile) },
                                        onOpen = { onOpenApp(item.component, label, it) },
                                    )
                                }
                                is TileContent.Widget -> WidgetTile(
                                    item, widgets, editing, modifier, onEdit = { onEdit(tile) },
                                )
                                is TileContent.StickyNote, TileContent.AllApps -> BuiltInTile(
                                    tile, store, colors, editing, modifier,
                                    panelColor = surface.color,
                                    onEdit = { onEdit(tile) }, onOpen = onOpenPanel,
                                )
                            }
                        }
                    }
                    moving?.let { move ->
                        val region = move.tile.region.copy(cell = move.destination)
                        val first = maxOf(region.cell.row, group.rows.first)
                        val last = minOf(region.bottom, group.rows.last + 1)
                        val width = minOf(region.right, page.columns) - region.cell.column
                        if (first < last && width > 0) {
                            val allowed = region.bottom <= rowCount && page.canPlace(region, replacing = move.tile.cell)
                            val tint = if (allowed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            Box(
                                Modifier.offset(margin + pitch * region.cell.column, pitch * (first - group.rows.first))
                                    .size(pitch * width - gap, pitch * (last - first) - gap)
                                    .background(tint.copy(alpha = 0.30f))
                                    .border(2.dp, tint),
                            )
                        }
                    }
                }
            }
            if (fillerHeight > 0.dp) {
                item(key = "blank") {
                    Box(
                        Modifier.fillMaxWidth().height(fillerHeight).then(blankSpace),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!editing && page.tiles.all { it.content == TileContent.AllApps }) {
                            Text(
                                stringResource(R.string.empty_home),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.combinedClickable(
                                    role = Role.Button,
                                    onClick = onEmptyLongPress,
                                    onLongClick = onEmptyLongPress,
                                ).padding(12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class TileMove(val tile: Tile, val destination: Cell)

private fun Modifier.gridDrag(
    cell: Cell, pitch: Dp, direction: LayoutDirection, columns: Int, rows: Int,
    relative: Boolean = false,
    onStart: () -> Unit,
    onChange: (Cell) -> Unit,
    onFinish: (Boolean) -> Unit,
) = pointerInput(cell, pitch, direction, columns, rows, relative) {
    val step = pitch.toPx()
    var start = Offset.Zero
    detectDragGesturesAfterLongPress(
        onDragStart = { start = it; onStart() },
        onDragEnd = { onFinish(true) },
        onDragCancel = { onFinish(false) },
    ) { change, _ ->
        val point = change.position
        val sign = if (direction == LayoutDirection.Ltr) 1 else -1
        val columnOffset = if (relative) ((point.x - start.x) * sign / step).roundToInt()
        else floor((if (sign == 1) point.x else size.width - point.x) / step).toInt()
        val rowOffset = if (relative) ((point.y - start.y) / step).roundToInt() else floor(point.y / step).toInt()
        onChange(Cell(
            (cell.column + columnOffset).coerceIn(0, columns - 1),
            (cell.row + rowOffset).coerceIn(0, rows - 1),
        ))
    }
}

@Composable
private fun AddCell(cell: Cell, modifier: Modifier, color: Color?, onAdd: (Cell) -> Unit) {
    val description = stringResource(R.string.add_tile_at, cell.row + 1, cell.column + 1)
    Box(
        modifier
            .background(color ?: MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.surfaceVariant)
            .semantics { contentDescription = description }
            .clickable(role = Role.Button) { onAdd(cell) },
        contentAlignment = Alignment.Center,
    ) {
        Text("+", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
private fun ShortcutTile(
    item: TileContent.Shortcut,
    entry: AppEntry?,
    label: String,
    textColor: Color,
    editing: Boolean,
    modifier: Modifier,
    onEdit: () -> Unit,
    onOpen: (Rect) -> Unit,
) {
    val bounds = remember { Rect() }
    Box(
        modifier.screenBounds(bounds)
            .semantics { if (!item.showLabel) contentDescription = label }
            .clickable(role = Role.Button) { if (editing) onEdit() else onOpen(bounds) },
    ) {
        if (item.showIcon) {
            AppIcon(entry, label, Modifier.align(Alignment.Center).size(32.dp), textColor)
        }
        if (item.showLabel) {
            Text(
                label,
                Modifier.align(if (item.showIcon) Alignment.BottomStart else Alignment.Center)
                    .padding(horizontal = 5.dp, vertical = 3.dp),
                color = textColor,
                style = if (item.showIcon) MaterialTheme.typography.labelSmall else MaterialTheme.typography.titleMedium,
                maxLines = if (item.showIcon) 1 else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun WidgetTile(
    item: TileContent.Widget,
    widgets: HomeWidgets,
    editing: Boolean,
    modifier: Modifier,
    onEdit: () -> Unit,
) {
    Box(modifier) {
        key(item.widgetId) {
            AndroidView(
                factory = { context ->
                    widgets.createView(context, item.widgetId) ?: TextView(context).apply {
                        setText(R.string.widget_unavailable)
                        gravity = Gravity.CENTER
                    }
                },
                modifier = Modifier.fillMaxSize(),
                update = {
                    (it as? HostedWidgetView)?.zeroPadding = item.zeroPadding
                    it.importantForAccessibility = if (editing) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                },
            )
        }
        if (editing) {
            val action = stringResource(R.string.edit_widget, item.label)
            Box(
                Modifier.fillMaxSize()
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f))
                    .semantics { contentDescription = action }
                    .clickable(role = Role.Button, onClick = onEdit)
            )
        }
    }
}

internal fun Modifier.screenBounds(bounds: Rect) = onGloballyPositioned { coordinates ->
    val position = coordinates.positionOnScreen()
    if (position.x.isFinite() && position.y.isFinite()) {
        val left = position.x.roundToInt()
        val top = position.y.roundToInt()
        bounds.set(left, top, left + coordinates.size.width, top + coordinates.size.height)
    }
}

private data class RowGroup(val rows: IntRange, val tiles: List<Tile>)

// Keep widgets that span rows in a single lazy item, so they are measured and drawn once.
private fun rowGroups(tiles: List<Tile>, rowCount: Int): List<RowGroup> = buildList {
    val byRow = tiles.groupBy { it.cell.row }
    var row = 0
    while (row < rowCount) {
        val start = row
        var end = start + 1
        val groupTiles = mutableListOf<Tile>()
        while (row < end) {
            val starting = byRow[row].orEmpty()
            groupTiles.addAll(starting)
            end = maxOf(end, starting.maxOfOrNull(Tile::bottom) ?: end)
            row++
        }
        add(RowGroup(start until end, groupTiles))
    }
}
