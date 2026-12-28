package io.github.pslyman.stylerunner

import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

private const val PAGE_TURN_HOLD_MILLIS = 450L
private const val SWAP_HOLD_MILLIS = 450L
private const val EDGE_SCROLL_HOLD_MILLIS = 240L

internal data class TileDragPreview(
    val sourceId: String,
    val tile: Tile,
    val drop: TileDrop? = null,
    val allowed: Boolean = false,
)

internal class HomeTileDrag {
    val grids = mutableMapOf<String, TileDropGrid>()
    var preview by mutableStateOf<TileDragPreview?>(null)
        private set
    private var viewport: LayoutCoordinates? = null

    fun Modifier.dragBetweenPages(store: HomeStore, pager: PagerState, direction: Int) =
        onGloballyPositioned { viewport = it }.pointerInput(store, pager, direction) {
            val sideWidth = 30.dp.toPx()
            val scrollZone = 48.dp.toPx()
            val maxScrollSpeed = 720.dp.toPx()
            coroutineScope {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startViewport = viewport?.takeIf { it.isAttached } ?: return@awaitEachGesture
                    if (pager.isScrollInProgress) return@awaitEachGesture
                    val source = store.pages.getOrNull(pager.settledPage) ?: return@awaitEachGesture
                    val grid = grids[source.id] ?: return@awaitEachGesture
                    val origin = grid.pointAt(startViewport.localToRoot(down.position)) ?: return@awaitEachGesture
                    val tile = source.tiles.firstOrNull { grid.hits(it, origin) } ?: return@awaitEachGesture
                    val grab = grid.grabOffset(tile, origin)
                    val press = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                    press.consume()
                    var position = press.position
                    var moved = false
                    val dragging = TileDragPreview(source.id, tile)
                    var requestedPage = pager.currentPage
                    var hover: Pair<String, Tile>? = null
                    var hoveredAt = 0L
                    var requestedDrop: TileDrop? = null

                    fun sideEdge(): Int {
                        val step = when {
                            position.x < sideWidth -> -direction
                            position.x > size.width - sideWidth -> direction
                            else -> 0
                        }
                        return step.takeIf { pager.currentPage + it in store.pages.indices } ?: 0
                    }

                    fun scrollEdge(target: TileDropGrid?): Float =
                        if (moved && sideEdge() == 0) target?.scrollEdge(position.y, size.height, scrollZone) ?: 0f else 0f

                    fun updatePreview() {
                        val page = store.pages.getOrNull(pager.currentPage)?.takeIf { pager.currentPage == requestedPage }
                        val target = page?.let { grids[it.id] }
                        val layout = viewport?.takeIf { it.isAttached }
                        val point = layout?.let { target?.pointAt(it.localToRoot(position)) }
                        if (page == null || target == null || point == null) {
                            hover = null
                            requestedDrop = null
                            preview = dragging
                            return
                        }

                        val now = SystemClock.uptimeMillis()
                        val hovered = if (sideEdge() == 0 && scrollEdge(target) == 0f) {
                            page.tiles.firstOrNull { (page.id != source.id || it != tile) && target.hits(it, point) }
                        } else null
                        val nextHover = hovered?.let { page.id to it }
                        if (nextHover != hover) {
                            hover = nextHover
                            hoveredAt = now
                        }
                        val swap = hovered?.takeIf { now - hoveredAt >= SWAP_HOLD_MILLIS }
                        val cell = target.dropCell(tile, grab, point)
                        val drop = TileDrop(source.id, tile, page.id, cell, swap)
                        if (requestedDrop == drop) return
                        requestedDrop = drop
                        val choices = drop.placements()
                        val swapRows = if (source.id == page.id) target.rowCount else grid.rowCount
                        val allowed = choices.firstOrNull { choice ->
                            choice.cell.row + tile.rows <= target.rowCount &&
                                (swap == null || choice.swapCell.row + swap.rows <= swapRows) &&
                                choice.place(source, page) != null
                        }
                        preview = dragging.copy(drop = allowed ?: choices.first(), allowed = allowed != null)
                    }

                    preview = dragging
                    val heldDrag = launch {
                        var side = 0
                        var turnAt = 0L
                        var scrollDirection = 0f
                        var scrollAt = 0L
                        var lastFrame = withFrameNanos { it }
                        while (true) {
                            val frame = withFrameNanos { it }
                            val seconds = ((frame - lastFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
                            lastFrame = frame
                            val now = SystemClock.uptimeMillis()
                            val nextSide = sideEdge()
                            if (side != nextSide) {
                                side = nextSide
                                turnAt = now + PAGE_TURN_HOLD_MILLIS
                            }
                            if (side != 0 && now >= turnAt && requestedPage == pager.currentPage) {
                                requestedPage = pager.currentPage + side
                                pager.requestScrollToPage(requestedPage)
                                turnAt = now + PAGE_TURN_HOLD_MILLIS
                            }

                            val target = store.pages.getOrNull(pager.currentPage)?.let { grids[it.id] }
                            val speed = scrollEdge(target)
                            if (speed.sign != scrollDirection) {
                                scrollDirection = speed.sign
                                scrollAt = now + EDGE_SCROLL_HOLD_MILLIS
                            }
                            if (speed != 0f && now >= scrollAt && requestedPage == pager.currentPage) {
                                target?.scrollBy(speed * maxScrollSpeed * seconds)
                            }
                            updatePreview()
                        }
                    }

                    try {
                        updatePreview()
                        while (true) {
                            // Once the tile is held, take even a fast first move before the inner list's scroll detector.
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes
                                .firstOrNull { it.id == press.id } ?: break
                            if (change.isConsumed) break
                            position = change.position
                            moved = moved || (position - press.position).getDistance() >= viewConfiguration.touchSlop
                            val released = change.changedToUp()
                            change.consume()
                            updatePreview()
                            if (released) {
                                preview?.takeIf { it.allowed }?.drop?.let(store::moveTile)
                                break
                            }
                        }
                    } finally {
                        heldDrag.cancel()
                        preview = null
                    }
                }
            }
        }
}

internal class TileDropGrid(
    private val scroll: LazyListState,
    private val direction: LayoutDirection,
    private val margin: Int,
    private val pitch: Int,
    private val gap: Int,
    private val rows: GridRows,
    private val columns: Int,
    val rowCount: Int,
) {
    var coordinates: LayoutCoordinates? = null

    fun pointAt(rootPoint: Offset): Offset? {
        val layout = coordinates?.takeIf { it.isAttached } ?: return null
        val local = layout.localPositionOf(layout.findRootCoordinates(), rootPoint)
        val x = if (direction == LayoutDirection.Ltr) local.x else layout.size.width - local.x
        val list = scroll.layoutInfo
        val anchor = list.visibleItemsInfo.firstOrNull { it.key is Int } ?: return null
        val y = local.y + list.viewportStartOffset - anchor.offset + rows.top(anchor.key as Int)
        return Offset(x - margin, y)
    }

    fun hits(tile: Tile, point: Offset): Boolean {
        val left = tile.cell.column * pitch
        val right = tile.right * pitch - gap
        return point.x >= left && point.x < right &&
            point.y >= rows.top(tile.cell.row) && point.y < rows.top(tile.bottom) - gap
    }

    fun scrollEdge(y: Float, height: Int, zone: Float): Float {
        val layout = scroll.layoutInfo
        val top = layout.beforeContentPadding + zone
        val bottom = height - layout.afterContentPadding - zone
        val amount = when {
            y < top && scroll.canScrollBackward -> (y - top) / zone
            y > bottom && scroll.canScrollForward -> (y - bottom) / zone
            else -> return 0f
        }
        return amount.sign * abs(amount).coerceIn(0.25f, 1f)
    }

    suspend fun scrollBy(pixels: Float) {
        scroll.scrollBy(pixels)
    }

    fun grabOffset(tile: Tile, point: Offset) =
        Offset(point.x / pitch - tile.cell.column, (point.y - rows.top(tile.cell.row)) / pitch)

    fun dropCell(tile: Tile, grab: Offset, point: Offset) = Cell(
        (point.x / pitch - grab.x).roundToInt().coerceIn(0, (columns - tile.columns).coerceAtLeast(0)),
        rows.nearestRowOffset(point.y - grab.y * pitch).coerceIn(0, (rowCount - tile.rows).coerceAtLeast(0)),
    )
}
