package io.github.pslyman.stylerunner

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

internal const val GRADIENT_START = 0xFF2262B3.toInt()
internal const val GRADIENT_END = 0xFF12645B.toInt()

data class TileGradient(val enabled: Boolean = false, val start: Int = GRADIENT_START, val end: Int = GRADIENT_END)

internal class TileSurface(
    val color: Color,
    private val start: Offset = Offset.Zero,
    private val end: Offset = Offset.Zero,
    private val gradient: TileGradient? = null,
) {
    val fill: Modifier = if (gradient == null) Modifier.background(color) else Modifier.drawWithCache {
        val brush = Brush.linearGradient(
            listOf(Color(gradient.start), Color(gradient.end)),
            start = Offset(start.x.dp.toPx(), start.y.dp.toPx()),
            end = Offset(end.x.dp.toPx(), end.y.dp.toPx()),
        )
        onDrawBehind { drawRect(brush) }
    }
}

internal fun HomeColors.surfaceFor(
    tile: Tile,
    page: HomePage,
    pitch: Dp,
    gap: Dp,
    direction: LayoutDirection,
): TileSurface {
    val override = tile.backgroundColor
    if (!gradient.enabled || (override != null && override != android.graphics.Color.TRANSPARENT)) {
        return TileSurface(Color(override ?: this.tile))
    }
    val column = if (direction == LayoutDirection.Ltr) tile.cell.column else page.columns - tile.right
    val origin = Offset(pitch.value * column, pitch.value * tile.cell.row)
    val halfCell = (pitch.value - gap.value) / 2f
    val start = Offset(halfCell, halfCell)
    val end = Offset(
        pitch.value * (page.columns - 1) + halfCell,
        pitch.value * (page.occupiedRows - 1) + halfCell,
    )
    val center = origin + Offset((pitch.value * tile.columns - gap.value) / 2, (pitch.value * tile.rows - gap.value) / 2)
    val vector = end - start
    val relativeCenter = center - start
    val fraction = ((relativeCenter.x * vector.x + relativeCenter.y * vector.y) / vector.getDistanceSquared())
        .coerceIn(0f, 1f)
    return TileSurface(lerp(Color(gradient.start), Color(gradient.end), fraction), start - origin, end - origin, gradient)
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
                Column {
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
