package io.github.pslyman.stylerunner

import android.app.WallpaperColors
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal const val AERO_BASE_COLOR = 0xFF151C27.toInt()
internal const val AERO_FALLBACK_ACCENT = 0xFF619BE3.toInt()

internal data class AeroSettings(
    val enabled: Boolean = false,
    val glassStrength: Int = 65,
    val customAccent: Int? = null,
) {
    fun palette(wallpaperAccent: Int) = AeroPalette(Color(customAccent ?: wallpaperAccent), glassStrength / 100f)
}

internal class AeroPalette(private val accent: Color, private val glass: Float) {
    private val tileAccent = lerp(Color.Black, accent, 0.78f)
    val controlAccent = lerp(Color(0xFFE8EBF0), accent, 0.34f)
    val controlContainer = lerp(Color(AERO_BASE_COLOR), tileAccent, 0.24f)

    fun tileColor(base: Color, featured: Boolean, hasReadingContent: Boolean, preserveBaseColor: Boolean = false): Color {
        val tint = when {
            featured -> lerp(base, tileAccent, 0.36f)
            preserveBaseColor -> base
            else -> lerp(base, tileAccent, 0.12f)
        }
        val transparency = if (featured || hasReadingContent) 0.16f else 0.26f
        return tint.copy(alpha = base.alpha * (1f - glass * transparency))
    }

    fun tileRim(featured: Boolean, baseAlpha: Float = 1f): Color? {
        if (glass == 0f) return null
        val strength = if (featured) 0.36f else 0.23f
        return lerp(accent, Color.White, 0.52f).copy(alpha = baseAlpha * glass * strength)
    }
}

internal fun WallpaperColors?.aeroAccent(): Int? {
    if (this == null) return null
    val hsl = FloatArray(3)
    return listOfNotNull(primaryColor, secondaryColor, tertiaryColor).firstNotNullOfOrNull { candidate ->
        val color = candidate.toArgb()
        ColorUtils.colorToHSL(color, hsl)
        color.takeIf { hsl[1] >= 0.14f && hsl[2] in 0.08f..0.92f }
    }
}

@Composable
internal fun aeroWallpaperAccent(store: HomeStore, showSystemWallpaper: Boolean, systemAccent: Int?): Int {
    if (showSystemWallpaper) return systemAccent ?: AERO_FALLBACK_ACCENT
    val background = store.background
    if (background.visibleImage == null) return background.color
    val images = store.images
    val color by produceState<Int?>(null, images, background) {
        value = withContext(Dispatchers.IO) { images.localWallpaperColors(background).aeroAccent() }
    }
    return color ?: AERO_FALLBACK_ACCENT
}

@Composable
internal fun AeroEditor(store: HomeStore, wallpaperAccent: Int, onClose: () -> Unit) {
    var choosingAccent by rememberSaveable { mutableStateOf(false) }
    val settings = store.aero
    var strength by rememberSaveable(settings.glassStrength) { mutableIntStateOf(settings.glassStrength) }
    if (choosingAccent) {
        ColorPicker(
            title = stringResource(R.string.aero_custom_accent),
            current = settings.customAccent ?: wallpaperAccent,
            fallback = wallpaperAccent,
            resetLabel = stringResource(R.string.aero_wallpaper_accent),
            onClose = { choosingAccent = false },
            onSave = { accent ->
                store.updateAero(settings.copy(customAccent = accent))
                choosingAccent = false
            },
        )
        return
    }
    val palette = settings.takeIf { it.enabled }?.copy(glassStrength = strength)?.palette(wallpaperAccent)
    val colors = store.colors
    val glassLabel = stringResource(R.string.aero_glass_strength)
    val commitGlass = {
        if (strength != store.aero.glassStrength) store.updateAero(store.aero.copy(glassStrength = strength))
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.aero_appearance)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ToggleOption(stringResource(R.string.use_aero), settings.enabled) {
                    store.updateAero(settings.copy(enabled = it))
                }
                Row(
                    Modifier.fillMaxWidth().background(
                        Brush.horizontalGradient(listOf(Color(0xFF121825), Color(settings.customAccent ?: wallpaperAccent))),
                    ).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (featured in listOf(false, true)) {
                        fun previewColor(base: Int) = palette?.tileColor(Color(base), featured, hasReadingContent = false)
                            ?: Color(base)
                        val rim = palette?.tileRim(featured)
                        val surface = if (colors.gradient.enabled) {
                            val start = previewColor(colors.gradient.start)
                            val end = previewColor(colors.gradient.end)
                            TileSurface(lerp(start, end, 0.5f), Brush.linearGradient(listOf(start, end)), rim)
                        } else {
                            TileSurface(previewColor(colors.tile), rim = rim)
                        }
                        Box(Modifier.weight(1f).height(52.dp).then(surface.fill), contentAlignment = Alignment.Center) {
                            Text(
                                stringResource(if (featured) R.string.aero_featured_tile else R.string.aero_default_tile),
                                color = Color(colors.text), style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
                Text(
                    stringResource(R.string.aero_glass_percent, strength),
                    Modifier.padding(top = 14.dp),
                )
                Slider(
                    value = strength.toFloat(),
                    onValueChange = { strength = it.roundToInt() },
                    modifier = Modifier.semantics { contentDescription = glassLabel },
                    onValueChangeFinished = commitGlass, valueRange = 0f..100f,
                )
                Column(Modifier.selectableGroup()) {
                    RadioOption(stringResource(R.string.aero_wallpaper_accent), settings.customAccent == null) {
                        store.updateAero(settings.copy(customAccent = null))
                    }
                    RadioOption(stringResource(R.string.aero_custom_accent), settings.customAccent != null) {
                        choosingAccent = true
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { commitGlass(); onClose() }) { Text(stringResource(R.string.done)) } },
    )
}

@Composable
internal fun AeroTileOption(tile: Tile, onChange: (Tile) -> Unit) {
    val hasFill = tile.backgroundColor?.let { Color(it).alpha > 0f } ?: true
    ToggleOption(
        stringResource(R.string.aero_feature_tile),
        checked = tile.aeroAccent && hasFill,
        enabled = hasFill,
    ) { onChange(tile.copy(aeroAccent = it)) }
    if (!hasFill) {
        Text(stringResource(R.string.aero_transparent_tile), style = MaterialTheme.typography.bodySmall)
    }
}
