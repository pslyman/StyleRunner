package io.github.pslyman.stylerunner

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

internal const val GRADIENT_START = 0xFF2262B3.toInt()
internal const val GRADIENT_END = 0xFF12645B.toInt()

data class TileGradient(val enabled: Boolean = false, val start: Int = GRADIENT_START, val end: Int = GRADIENT_END)

internal class TileSurface(
    val color: Color,
    private val gradient: Brush? = null,
    private val rim: Color? = null,
) {
    val fill: Modifier = if (gradient == null && rim == null) Modifier.background(color) else Modifier.drawBehind {
        if (gradient == null) drawRect(color) else drawRect(gradient)
        if (rim != null) {
            val stroke = 1.dp.toPx()
            drawLine(rim, Offset(0f, stroke / 2), Offset(size.width, stroke / 2), strokeWidth = stroke)
        }
    }
}

internal fun HomeColors.surfaceFor(
    tile: Tile,
    page: HomePage,
    pitch: Dp,
    gap: Dp,
    direction: LayoutDirection,
    rows: GridRows,
    density: Density,
    aero: AeroPalette?,
): TileSurface {
    val custom = tile.backgroundColor?.let { Color(it) }
    if (custom?.alpha == 0f) return TileSurface(custom)
    val reading = tile.content is TileContent.StickyNote || tile.content == TileContent.ClockDate
    fun finished(base: Color) = aero?.tileColor(base, tile.aeroAccent, reading, preserveBaseColor = custom != null) ?: base
    val rim = aero?.tileRim(tile.aeroAccent, custom?.alpha ?: 1f)
    if (custom != null || !gradient.enabled) {
        return TileSurface(finished(custom ?: Color(this.tile)), rim = rim)
    }
    val column = if (direction == LayoutDirection.Ltr) tile.cell.column else page.columns - tile.right
    fun rowTop(row: Int) = with(density) { rows.top(row).toDp().value }
    fun rowHeight(row: Int, count: Int) = with(density) { rows.height(row, count).toDp().value }
    val lastRow = page.occupiedRows - 1
    val origin = Offset(pitch.value * column, rowTop(tile.cell.row))
    val halfCell = (pitch.value - gap.value) / 2f
    val start = Offset(halfCell, rowHeight(0, 1) / 2f)
    val end = Offset(
        pitch.value * (page.columns - 1) + halfCell,
        rowTop(lastRow) + rowHeight(lastRow, 1) / 2f,
    )
    val center = origin + Offset((pitch.value * tile.columns - gap.value) / 2, rowHeight(tile.cell.row, tile.rows) / 2)
    val vector = end - start
    val relativeCenter = center - start
    val fraction = ((relativeCenter.x * vector.x + relativeCenter.y * vector.y) / vector.getDistanceSquared())
        .coerceIn(0f, 1f)
    val topColor = finished(Color(gradient.start))
    val bottomColor = finished(Color(gradient.end))
    val brush = with(density) {
        Brush.linearGradient(
            listOf(topColor, bottomColor),
            start = Offset((start.x - origin.x).dp.toPx(), (start.y - origin.y).dp.toPx()),
            end = Offset((end.x - origin.x).dp.toPx(), (end.y - origin.y).dp.toPx()),
        )
    }
    return TileSurface(lerp(topColor, bottomColor, fraction), brush, rim)
}

@Composable
internal fun TileGradientEditor(gradient: TileGradient, onChange: (TileGradient) -> Unit, onClose: () -> Unit) {
    var editingStart by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val start = editingStart
    if (start != null) {
        ColorPicker(
            title = stringResource(if (start) R.string.gradient_start else R.string.gradient_end),
            current = if (start) gradient.start else gradient.end,
            fallback = if (start) GRADIENT_START else GRADIENT_END,
            resetLabel = stringResource(R.string.default_color),
            onClose = { editingStart = null },
            onSave = {
                onChange(if (start) gradient.copy(start = it ?: GRADIENT_START) else gradient.copy(end = it ?: GRADIENT_END))
                editingStart = null
            },
        )
    } else {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.tile_gradient)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ToggleOption(stringResource(R.string.use_tile_gradient), gradient.enabled) {
                        onChange(gradient.copy(enabled = it))
                    }
                    ColorOption(stringResource(R.string.gradient_start), gradient.start) { editingStart = true }
                    ColorOption(stringResource(R.string.gradient_end), gradient.end) { editingStart = false }
                }
            },
            confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
        )
    }
}
