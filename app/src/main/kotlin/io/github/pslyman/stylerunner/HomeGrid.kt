package io.github.pslyman.stylerunner

import android.content.ComponentName
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.floor
import kotlin.math.roundToInt

@Composable
internal fun HomeGrid(
    page: HomePage,
    pageScroll: HomePageScroll,
    contentPadding: PaddingValues,
    modifier: Modifier,
    entries: Map<ComponentName, AppEntry>,
    aliases: Map<String, String>,
    colors: HomeColors,
    aero: AeroPalette?,
    store: HomeStore,
    widgets: HomeWidgets,
    drawerOrigins: DrawerTileOrigins,
    editing: Boolean,
    tileDrag: HomeTileDrag,
    bendTiles: Boolean,
    animateFolderPreviews: Boolean,
    pageOffset: () -> Float,
    expandOnLaunch: Boolean,
    returnMotion: HomeReturnMotion,
    lockProgress: State<Float>?,
    onEmptyLongPress: () -> Unit,
    onEmptyDoubleTap: (() -> Unit)?,
    onEditHome: () -> Unit,
    onSettings: () -> Unit,
    onAdd: (Cell) -> Unit,
    onAddRegion: (GridRegion) -> Unit,
    onRowsMeasured: (Int) -> Unit,
    onEdit: (Tile) -> Unit,
    onOpenApp: (ShortcutVisual, ShortcutOrigin, Drawable?) -> Unit,
    onTileActions: (TileActionsRequest) -> Unit,
    onOpenPanel: (TilePanelRequest) -> Unit,
) {
    val scroll = pageScroll.list
    val longPress by rememberUpdatedState(onEmptyLongPress)
    val doubleTap by rememberUpdatedState(onEmptyDoubleTap)
    val handlesDoubleTap = onEmptyDoubleTap != null
    val blankSpace = Modifier.pointerInput(handlesDoubleTap) {
        detectTapGestures(
            onLongPress = { longPress() },
            onDoubleTap = if (handlesDoubleTap) { { doubleTap?.invoke() } } else null,
        )
    }
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val radius = store.tileCornerRadius.dp
    val tileShape = remember(radius) { RoundedCornerShape(radius) }
    val regionSelected by rememberUpdatedState(onAddRegion)
    var selection by remember(page.id, page.columns, editing) { mutableStateOf<GridRegion?>(null) }
    val moving = if (editing) tileDrag.preview else null
    val bend = bendTiles && !editing
    val drop = moving?.drop
    val dropRegions = buildList {
        if (drop?.pageId == page.id) add(drop.tile.region.copy(cell = drop.cell))
        if (drop?.sourceId == page.id && drop.swap != null) add(drop.swap.region.copy(cell = drop.swapCell))
    }
    val dropColor = if (moving?.allowed == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    val cascadePosition: (Tile) -> Int = { tile ->
        tile.cell.row + if (direction == LayoutDirection.Ltr) tile.cell.column else page.columns - tile.right
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val gapPx = with(density) { 4.dp.roundToPx() }
        val marginPx = with(density) { (if (store.compactHomeMargins) 8.dp else 16.dp).roundToPx() }
        val pitchPx = ((constraints.maxWidth - marginPx * 2 + gapPx) / page.columns).coerceAtLeast(gapPx + 1)
        val gap = with(density) { gapPx.toDp() }
        val margin = with(density) { marginPx.toDp() }
        val pitch = with(density) { pitchPx.toDp() }
        val cellSize = pitch - gap
        val paddingHeight = with(density) {
            contentPadding.calculateTopPadding().roundToPx() + contentPadding.calculateBottomPadding().roundToPx()
        }
        val height = (constraints.maxHeight - paddingHeight).coerceAtLeast(0)
        val fitViewport = store.screenHeaders == ScreenHeaders.HIDDEN
        val layoutRows = page.rowCount ?: page.occupiedRows
        val rows = remember(height, pitchPx, gapPx, fitViewport, layoutRows) {
            GridRows(height, pitchPx, gapPx, fitViewport, layoutRows)
        }
        SideEffect { pageScroll.rows = rows }
        fun rowTop(row: Int) = with(density) { rows.top(row).toDp() }
        fun rowHeight(row: Int, count: Int) = with(density) { rows.height(row, count).toDp() }
        val rowCount = page.rowCount ?: if (editing) {
            maxOf(page.occupiedRows + 1, rows.rowsThatFit)
        } else page.occupiedRows
        val dropLayout = if (editing) {
            val grid = remember(scroll, direction, marginPx, pitchPx, gapPx, rows, page.columns, rowCount) {
                TileDropGrid(scroll, direction, marginPx, pitchPx, gapPx, rows, page.columns, rowCount)
            }
            DisposableEffect(tileDrag, page.id, grid) {
                tileDrag.grids[page.id] = grid
                onDispose {
                    if (tileDrag.grids[page.id] === grid) tileDrag.grids.remove(page.id)
                }
            }
            Modifier.onGloballyPositioned { grid.coordinates = it }
        } else Modifier
        if (editing) SideEffect { onRowsMeasured(rowCount) }
        val groups = remember(page.tiles, rowCount) { rowGroups(page.tiles, rowCount) }
        val cascadeStart = remember(scroll, groups, direction, page.columns) {
            derivedStateOf {
                scroll.layoutInfo.visibleItemsInfo.asSequence()
                    .mapNotNull { groups.getOrNull(it.index) }
                    .flatMap { it.tiles.asSequence() }
                    .minOfOrNull(cascadePosition) ?: 0
            }
        }
        val fillerHeight = with(density) { (height - rows.height(0, rowCount)).coerceAtLeast(0).toDp() }
        val selectionColor = if (selection?.let { page.canPlace(it) } == false) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer
        }
        LazyColumn(
            Modifier.fillMaxSize().then(dropLayout),
            state = scroll,
            contentPadding = contentPadding,
            overscrollEffect = rememberOverscrollEffect(),
        ) {
            items(groups, key = { it.rows.first }) { group ->
                val groupTop = rowTop(group.rows.first)
                val trailingGap = if (group.rows.last == rowCount - 1) 0.dp else gap
                Box(Modifier.fillMaxWidth().height(rowHeight(group.rows.first, group.rows.count()) + trailingGap)) {
                    Box(Modifier.fillMaxSize().then(blankSpace))
                    if (editing) {
                        for (row in group.rows) {
                            for (column in 0 until page.columns) {
                                if (group.tiles.none { it.covers(column, row) }) {
                                    val cell = Cell(column, row)
                                    AddCell(
                                        cell,
                                        Modifier.offset(margin + pitch * column, rowTop(row) - groupTop)
                                            .size(cellSize, rowHeight(row, 1))
                                            .gridDrag(cell, pitch, rows, direction, page.columns, rowCount,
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
                            val actionAnchor = remember { ShortcutOrigin() }
                            val rowOffset = rowTop(tile.cell.row) - groupTop
                            val columnBias = (tile.cell.column + tile.columns / 2f) * 2f / page.columns - 1f
                            val tileMotion = if (bend) Modifier.bendTile(columnBias, pageOffset) else Modifier
                            val movingTile = moving?.sourceId == page.id && moving.tile == tile
                            val swappingTile = moving?.allowed == true && drop?.pageId == page.id && drop.swap == tile
                            val modifier = Modifier
                                .offset(margin + pitch * tile.cell.column, rowOffset)
                                .size(pitch * tile.columns - gap, rowHeight(tile.cell.row, tile.rows))
                                .alpha(if (movingTile || swappingTile) 0.45f else 1f)
                                .then(tileMotion)
                                .then(
                                    if (editing) Modifier else Modifier
                                        .cascadeTile(returnMotion, lockProgress, cascadeStart, cascadePosition(tile))
                                        .onGloballyPositioned { actionAnchor.coordinates = it },
                                )
                            val surface = remember(colors, tile, page, pitch, gap, direction, rows, density, aero) {
                                colors.surfaceFor(tile, page, pitch, gap, direction, rows, density, aero)
                            }
                            val tileText = Color(tile.textColor ?: colors.text)
                            val openActions: (String) -> Unit = { label ->
                                val bounds = actionAnchor.coordinates?.takeIf { it.isAttached }?.boundsInRoot()
                                if (bounds != null && !bounds.isEmpty) {
                                    onTileActions(TileActionsRequest(page.id, tile, label, bounds, surface.color, tileText))
                                }
                            }
                            when (val item = tile.content) {
                                is TileContent.Shortcut -> {
                                    val entry = entries[item.component]
                                    val label = aliases[item.component.flattenToString()] ?: entry?.label ?: item.label
                                    val visual = ShortcutVisual(
                                        item, label, tileText, surface.color, store.tileLabelPosition, radius,
                                    )
                                    ShortcutTile(
                                        visual, entry, editing, expandOnLaunch, modifier, surface.fill,
                                        onEdit = { onEdit(tile) },
                                        onActions = { openActions(label) },
                                        onOpen = { origin, icon -> onOpenApp(visual, origin, icon) },
                                    )
                                }
                                is TileContent.Widget -> {
                                    val component = remember(item, widgets, entries) { if (item.launchAppOnTap) widgets.providerApp(item) else null }
                                    val entry = entries[component]
                                    val launch = component?.let {
                                        val label = aliases[it.flattenToString()] ?: entry?.label ?: item.label
                                        ShortcutVisual(
                                            TileContent.Shortcut(it, label, showLabel = false), label,
                                            Color(tile.textColor ?: colors.text), surface.color, store.tileLabelPosition, radius,
                                            allowClippedSource = true,
                                        )
                                    }
                                    val icon = if (launch != null) rememberAppIcon(entry, component) else null
                                    WidgetTile(
                                        item, widgets, editing, modifier.clip(tileShape).then(surface.fill),
                                        contentOffset = tile.widgetOffset,
                                        onEdit = { onEdit(tile) },
                                        onActions = { openActions(item.label) },
                                        onLaunch = launch?.takeIf { item.widgetId > 0 }?.let { preview ->
                                            { origin -> onOpenApp(preview, origin, icon) }
                                        },
                                        onReconnect = { widgets.reconnect(page.id, tile) },
                                    )
                                }
                                is TileContent.StickyNote, is TileContent.Folder, TileContent.AllApps, TileContent.ClockDate -> BuiltInTile(
                                    tile, page.id, drawerOrigins, store, colors, editing, modifier.clip(tileShape).then(surface.fill),
                                    entries = entries, animateFolderPreview = animateFolderPreviews,
                                    panelColor = surface.color,
                                    onEdit = { onEdit(tile) }, onActions = openActions, onOpen = onOpenPanel,
                                )
                            }
                        }
                    }
                    for (region in dropRegions) {
                        val first = maxOf(region.cell.row, group.rows.first)
                        val last = minOf(region.bottom, group.rows.last + 1)
                        val width = minOf(region.right, page.columns) - region.cell.column
                        if (first < last && width > 0) {
                            Box(
                                Modifier.offset(margin + pitch * region.cell.column, rowTop(first) - groupTop)
                                    .size(pitch * width - gap, rowHeight(first, last - first))
                                    .background(dropColor.copy(alpha = 0.30f))
                                    .border(2.dp, dropColor),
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
                        if (!editing && fillerHeight >= 160.dp && page.tiles.all { it.content == TileContent.AllApps }) {
                            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    stringResource(R.string.empty_home), color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                FilledTonalButton(onClick = onEditHome, modifier = Modifier.padding(top = 8.dp)) {
                                    Text(stringResource(R.string.edit_home))
                                }
                                TextButton(onClick = onSettings) { Text(stringResource(R.string.settings)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun Modifier.gridDrag(
    cell: Cell, pitch: Dp, gridRows: GridRows, direction: LayoutDirection, columns: Int, rows: Int,
    onStart: () -> Unit,
    onChange: (Cell) -> Unit,
    onFinish: (Boolean) -> Unit,
) = pointerInput(cell, pitch, gridRows, direction, columns, rows) {
    val step = pitch.toPx()
    detectDragGesturesAfterLongPress(
        onDragStart = { onStart() },
        onDragEnd = { onFinish(true) },
        onDragCancel = { onFinish(false) },
    ) { change, _ ->
        val point = change.position
        val sign = if (direction == LayoutDirection.Ltr) 1 else -1
        val columnOffset = floor((if (sign == 1) point.x else size.width - point.x) / step).toInt()
        val rowOffset = gridRows.rowAt(gridRows.top(cell.row) + point.y) - cell.row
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
    visual: ShortcutVisual,
    entry: AppEntry?,
    editing: Boolean,
    expandOnLaunch: Boolean,
    modifier: Modifier,
    fill: Modifier,
    onEdit: () -> Unit,
    onActions: () -> Unit,
    onOpen: (ShortcutOrigin, Drawable?) -> Unit,
) {
    val origin = remember(visual.item.component) { ShortcutOrigin() }
    DisposableEffect(origin) { onDispose { origin.coordinates = null } }
    val icon = if (visual.item.showIcon) rememberAppIcon(entry, visual.item.component) else null
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (!editing && pressed) (if (expandOnLaunch) 0.98f else 0.945f) else 1f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 544f),
        label = "shortcut press",
    )
    val pressFeedback = if (editing) Modifier else Modifier.pointerInput(Unit) {
        // Clickable delays its press indication inside a scroller. Observe touch directly
        // for immediate feedback while leaving clicks and scrolls to their existing handlers.
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            pressed = true
            try {
                awaitPointerEvent(PointerEventPass.Final) // Skip the down event consumed by clickable.
                do {
                    val change = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id }
                } while (change != null && change.pressed && !change.isConsumed)
            } finally {
                pressed = false
            }
        }
    }
    Box(
        modifier.onGloballyPositioned { origin.coordinates = it }
            .then(pressFeedback)
            .semantics { if (!visual.item.showLabel) contentDescription = visual.label }
            .combinedClickable(
                role = Role.Button,
                onLongClickLabel = if (editing) null else stringResource(R.string.tile_actions),
                onLongClick = onActions.takeUnless { editing },
                onClick = { if (editing) onEdit() else onOpen(origin, icon) },
            )
            .graphicsLayer {
                shape = RoundedCornerShape(visual.cornerRadius)
                clip = true
                transformOrigin = TransformOrigin(0.35f, 0.5f)
                cameraDistance = maxOf(40.dp.toPx(), size.width * 0.5f)
                scaleX = scale
                scaleY = scale
                rotationY = (1f - scale).coerceAtLeast(0f) * 120f
            }
            .then(fill),
    ) {
        ShortcutContents(visual, icon)
    }
}

internal data class ShortcutVisual(
    val item: TileContent.Shortcut,
    val label: String,
    val textColor: Color,
    val background: Color,
    val labelPosition: TileLabelPosition,
    val cornerRadius: Dp = 0.dp,
    val allowClippedSource: Boolean = false,
)

@Composable
internal fun ShortcutContents(
    visual: ShortcutVisual,
    icon: Drawable?,
    modifier: Modifier = Modifier,
    iconModifier: Modifier = Modifier,
    labelModifier: Modifier = Modifier,
    centerIconProgress: () -> Float = { 0f },
) {
    val (item, label, textColor, _, labelPosition) = visual
    TileIconContents(
        label, textColor, labelPosition,
        modifier = modifier,
        showIcon = item.showIcon, showLabel = item.showLabel,
        iconModifier = iconModifier, labelModifier = labelModifier, centerIconProgress = centerIconProgress,
    ) { slotModifier ->
        AppIcon(icon, label, Modifier.size(32.dp).then(slotModifier), textColor)
    }
}

@Composable
internal fun TileIconContents(
    label: String,
    textColor: Color,
    labelPosition: TileLabelPosition,
    modifier: Modifier = Modifier,
    showIcon: Boolean,
    showLabel: Boolean = true,
    compactLabel: Boolean = showIcon,
    iconModifier: Modifier = Modifier,
    labelModifier: Modifier = Modifier,
    centerIconProgress: () -> Float = { 0f },
    iconContent: @Composable (Modifier) -> Unit,
) {
    if (showIcon && showLabel) {
        Layout(
            modifier = modifier.fillMaxSize(),
            content = {
                iconContent(iconModifier)
                TileLabel(label, textColor, labelPosition, compactLabel, maxLines = 1, modifier = labelModifier)
            },
        ) { children, constraints ->
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val labelView = children[1].measure(loose)
            val centered = labelPosition == TileLabelPosition.CENTER
            // Reserve space for the label before sizing the icon so large type fits small tiles.
            val labelSpace = if (centered) labelView.height else (labelView.height - tileLabelPadding.roundToPx()).coerceAtLeast(0)
            val iconView = children[0].measure(loose.copy(maxHeight = (height - labelSpace).coerceAtLeast(0)))
            layout(width, height) {
                val iconX = (width - iconView.width) / 2
                if (centered) {
                    val top = (height - iconView.height - labelView.height) / 2
                    iconView.place(iconX, lerp(top, (height - iconView.height) / 2, centerIconProgress()))
                    labelView.place((width - labelView.width) / 2, top + iconView.height)
                } else {
                    val labelOffset = labelPosition.alignment.align(
                        IntSize(labelView.width, labelView.height), IntSize(width, height), layoutDirection,
                    )
                    val iconCenterY = (height - iconView.height) / 2
                    val iconY = if (labelPosition.atTop) {
                        maxOf(iconCenterY, labelSpace)
                    } else minOf(iconCenterY, height - labelSpace - iconView.height)
                    iconView.place(iconX, lerp(iconY, iconCenterY, centerIconProgress()))
                    labelView.place(labelOffset.x, labelOffset.y)
                }
            }
        }
    } else {
        Box(modifier.fillMaxSize()) {
            if (showIcon) {
                iconContent(Modifier.align(Alignment.Center).then(iconModifier))
            }
            if (showLabel) {
                TileLabel(
                    label, textColor, labelPosition, compactLabel, maxLines = 2,
                    modifier = Modifier.align(labelPosition.alignment).then(labelModifier),
                )
            }
        }
    }
}

@Composable
private fun TileLabel(
    label: String,
    color: Color,
    position: TileLabelPosition,
    compact: Boolean,
    maxLines: Int,
    modifier: Modifier = Modifier,
) {
    val sizes = LocalAppearanceStore.current.fontSizes
    val style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.titleMedium
    Text(
        label,
        modifier.padding(tileLabelPadding),
        color = color,
        style = style.scaledBy(sizes.appLabels),
        maxLines = maxLines,
        textAlign = position.textAlign,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun WidgetTile(
    item: TileContent.Widget,
    widgets: HomeWidgets,
    editing: Boolean,
    modifier: Modifier,
    contentOffset: IntOffset,
    onEdit: () -> Unit,
    onActions: () -> Unit,
    onLaunch: ((ShortcutOrigin) -> Unit)?,
    onReconnect: () -> Unit,
) {
    val origin = remember(item.widgetId) { ShortcutOrigin() }
    DisposableEffect(origin) { onDispose { origin.coordinates = null } }
    val actionLabel = stringResource(R.string.tile_actions)
    val pixelOffset = with(LocalDensity.current) {
        IntOffset(contentOffset.x.dp.roundToPx(), contentOffset.y.dp.roundToPx())
    }
    val reconnecting = item.widgetId <= 0 && item.provider != null
    val nativeActions = onActions.takeIf { !editing && !reconnecting && onLaunch == null }
    Box(
        modifier.onGloballyPositioned { origin.coordinates = it }.then(
            if (nativeActions == null) Modifier else Modifier.semantics {
                onLongClick(actionLabel) {
                    nativeActions()
                    true
                }
            },
        ),
    ) {
        if (reconnecting) {
            Box(
                Modifier.fillMaxSize().combinedClickable(
                    role = Role.Button,
                    onLongClickLabel = actionLabel,
                    onLongClick = onActions.takeUnless { editing },
                    onClick = if (editing) onEdit else onReconnect,
                ).padding(tileLabelPadding),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.reconnect_widget, item.label), textAlign = TextAlign.Center)
            }
        } else key(item.widgetId) {
            AndroidView(
                factory = { context ->
                    FrameLayout(context).apply {
                        val widget = widgets.viewFor(context, item.widgetId)
                        if (widget != null) {
                            // Row regrouping or a screen move can mount the new tile before
                            // the old one is released. Only the container belongs to Compose.
                            widget.clearTileTouch()
                            (widget.parent as? ViewGroup)?.removeView(widget)
                            addView(widget, MATCH_PARENT, MATCH_PARENT)
                        } else {
                            addView(TextView(context).apply {
                                setText(R.string.widget_unavailable)
                                gravity = Gravity.CENTER
                            }, MATCH_PARENT, MATCH_PARENT)
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
                onRelease = { container ->
                    (container.getChildAt(0) as? HostedWidgetView)?.clearTileTouch()
                    container.removeAllViews()
                },
                update = { container ->
                    (container.getChildAt(0) as? HostedWidgetView)?.apply {
                        zeroPadding = item.zeroPadding
                        this.contentOffset = pixelOffset
                        this.onActions = nativeActions
                    }
                    container.importantForAccessibility = if (editing || onLaunch != null) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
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
        } else if (onLaunch != null) {
            Box(
                Modifier.fillMaxSize()
                    .semantics { contentDescription = item.label }
                    .combinedClickable(
                        role = Role.Button, onLongClickLabel = actionLabel, onLongClick = onActions,
                        onClick = { onLaunch(origin) },
                    ),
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
