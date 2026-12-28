package io.github.pslyman.stylerunner

import android.app.WallpaperColors
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

internal val LocalSystemWallpaperColors = compositionLocalOf<WallpaperColors?> { null }

@Composable
internal fun ColorPicker(
    title: String,
    current: Int?,
    fallback: Int,
    resetLabel: String,
    allowTransparent: Boolean = false,
    presets: List<Int> = colorPresets,
    textSurface: Int? = null,
    onClose: () -> Unit,
    onSave: (Int?) -> Unit,
) {
    val transparent = allowTransparent && current == AndroidColor.TRANSPARENT
    val initial = if (transparent) fallback else current ?: fallback
    var input by rememberSaveable(current, fallback) { mutableStateOf(if (transparent) "" else initial.hexColor()) }
    var hsv by rememberSaveable(current, fallback) { mutableStateOf(initial.hsv()) }
    var showWallpaper by rememberSaveable { mutableStateOf(false) }
    val color = input.parseHex()
    val (hue, saturation, brightness) = hsv
    fun selectColor(selected: Int) {
        input = selected.hexColor()
        hsv = selected.hsv()
    }
    fun adjust(h: Float = hue, s: Float = saturation, v: Float = brightness) {
        hsv = floatArrayOf(h, s, v)
        input = AndroidColor.HSVToColor(hsv).hexColor()
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val preview = color ?: if (transparent && input.isEmpty()) AndroidColor.TRANSPARENT else AndroidColor.HSVToColor(hsv)
                Swatch(preview, Modifier.fillMaxWidth().height(32.dp))
                OutlinedButton(onClick = { showWallpaper = !showWallpaper }) { Text(stringResource(R.string.pick_from_wallpaper)) }
                if (showWallpaper) WallpaperSwatches(color, textSurface, ::selectColor)
                ColorSwatches(presets, color, ::selectColor)
                ColorSlider(stringResource(R.string.color_hue), hue, 0f..359.99f, hueTrack) { adjust(h = it) }
                ColorSlider(
                    stringResource(R.string.color_saturation), saturation, 0f..1f,
                    listOf(Color.hsv(hue, 0f, brightness), Color.hsv(hue, 1f, brightness)),
                ) { adjust(s = it) }
                ColorSlider(
                    stringResource(R.string.color_brightness), brightness, 0f..1f,
                    listOf(Color.Black, Color.hsv(hue, saturation, 1f)),
                ) { adjust(v = it) }
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        it.parseHex()?.let { typed -> hsv = typed.hsv() }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.hex_color)) },
                    placeholder = if (transparent) { { Text(stringResource(R.string.transparent_color)) } } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    isError = color == null && input.isNotBlank(),
                )
                if (allowTransparent) {
                    TextButton(onClick = { onSave(AndroidColor.TRANSPARENT) }) {
                        Text(stringResource(R.string.transparent_color))
                    }
                }
                TextButton(onClick = { onSave(null) }) { Text(resetLabel) }
            }
        },
        confirmButton = {
            TextButton(enabled = color != null, onClick = { onSave(color) }) { Text(stringResource(R.string.save_tile)) }
        },
        dismissButton = { CancelButton(onClose) },
    )
}

@Composable
private fun ColorSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, track: List<Color>, onChange: (Float) -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Slider(
            value, onChange, valueRange = range,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label }.drawBehind {
                val inset = 10.dp.toPx()
                val thickness = 6.dp.toPx()
                val colors = if (layoutDirection == LayoutDirection.Ltr) track else track.asReversed()
                drawRoundRect(
                    Brush.horizontalGradient(colors, startX = inset, endX = size.width - inset),
                    topLeft = Offset(inset, (size.height - thickness) / 2),
                    size = Size((size.width - inset * 2).coerceAtLeast(0f), thickness),
                    cornerRadius = CornerRadius(thickness / 2),
                )
            },
            colors = SliderDefaults.colors(activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent),
        )
    }
}

@Composable
private fun ColorSwatches(colors: List<Int>, current: Int?, onSelect: (Int) -> Unit) {
    FlowRow(Modifier.fillMaxWidth()) {
        for (color in colors) {
            Box(
                Modifier.size(48.dp).semantics { contentDescription = color.hexColor() }
                    .selectable(color == current, role = Role.Button, onClick = { onSelect(color) }),
                contentAlignment = Alignment.Center,
            ) {
                val outline = if (color == current) Modifier.border(2.dp, MaterialTheme.colorScheme.primary) else Modifier
                Box(Modifier.size(38.dp).then(outline), contentAlignment = Alignment.Center) {
                    Swatch(color, Modifier.size(30.dp))
                }
            }
        }
    }
}

@Composable
private fun WallpaperSwatches(current: Int?, textSurface: Int?, onSelect: (Int) -> Unit) {
    val store = LocalAppearanceStore.current
    val background = store.background
    val systemColors = LocalSystemWallpaperColors.current
    val useLocalImage = !store.usesSystemWallpaper && background.visibleImage != null
    val wallpaper by produceState<List<Int>?>(null, background, useLocalImage, systemColors) {
        value = if (useLocalImage) {
            withContext(Dispatchers.IO) { store.images.localWallpaperColors(background).swatchColors() }
        } else systemColors.swatchColors()
    }
    val seeds = wallpaper
    if (seeds == null) {
        Text(stringResource(R.string.loading_wallpaper_colors))
    } else {
        if (seeds.isEmpty()) Text(stringResource(R.string.wallpaper_colors_fallback))
        val base = seeds.ifEmpty { listOf(background.color) }
        val accent = base.first()
        val options = base + ColorUtils.blendARGB(accent, AndroidColor.BLACK, 0.65f) +
            ColorUtils.blendARGB(accent, AndroidColor.WHITE, 0.7f)
        val readable = if (textSurface == null) options else {
            val surface = ColorUtils.setAlphaComponent(textSurface, 255)
            val opposite = if (ColorUtils.calculateContrast(AndroidColor.WHITE, surface) >= 4.5) AndroidColor.WHITE
            else AndroidColor.BLACK
            options.map { candidate ->
                (0..10).asSequence().map { ColorUtils.blendARGB(candidate, opposite, it / 10f) }
                    .first { ColorUtils.calculateContrast(it, surface) >= 4.5 }
            }
        }
        ColorSwatches(readable.distinct(), current, onSelect)
    }
}

internal fun WallpaperColors?.swatchColors(): List<Int> =
    if (this == null) emptyList() else listOfNotNull(primaryColor, secondaryColor, tertiaryColor).map { it.toArgb() }.distinct()

internal fun HomeColors.textContrastSurface(tileColor: Int? = null): Int = tileColor
    ?: if (gradient.enabled) ColorUtils.blendARGB(gradient.start, gradient.end, 0.5f) else tile

private val colorPresets = listOf(
    DEFAULT_TILE_COLOR, 0xFF2262B3.toInt(), 0xFFB63156.toInt(), 0xFFF1B85B.toInt(), DEFAULT_TEXT_COLOR,
)
private val hueTrack = (0..6).map { Color.hsv(it % 6 * 60f, 1f, 1f) }
private fun Int.hexColor() = "#%06X".format(Locale.ROOT, this and 0xFFFFFF)
private fun Int.hsv() = FloatArray(3).also { AndroidColor.colorToHSV(this, it) }
private fun String.parseHex(): Int? = trim().removePrefix("#")
    .takeIf { it.length == 6 && it.all { digit -> digit.digitToIntOrNull(16) != null } }
    ?.toIntOrNull(16)?.or(0xFF000000.toInt())
