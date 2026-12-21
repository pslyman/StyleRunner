package io.github.pslyman.stylerunner

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource

internal enum class ScreenHeaders(@get:StringRes val label: Int) {
    HIDDEN(R.string.headers_hidden),
    PER_PAGE(R.string.headers_per_page),
    NAVIGATION_ROW(R.string.headers_navigation_row);

    companion object {
        fun restore(value: String?, previouslyVisible: Boolean) =
            entries.find { it.name == value } ?: if (previouslyVisible) PER_PAGE else HIDDEN
    }
}

internal enum class HomeThemePreset(
    @get:StringRes val label: Int,
    @get:StringRes val description: Int,
    val colors: HomeColors,
    val cornerRadius: Int,
    val headers: ScreenHeaders,
    val backgroundColor: Int?,
) {
    WINDOWS_GRADIENT(
        R.string.theme_windows_gradient, R.string.theme_windows_gradient_description,
        HomeColors(GRADIENT_START, DEFAULT_TEXT_COLOR, TileGradient(enabled = true)),
        10, ScreenHeaders.HIDDEN, null,
    ),
    ZUNE(
        R.string.theme_zune, R.string.theme_zune_description,
        HomeColors(0xFF181818.toInt(), DEFAULT_TEXT_COLOR),
        0, ScreenHeaders.NAVIGATION_ROW, 0xFF000000.toInt(),
    ),
    WINDOWS_CLASSIC(
        R.string.theme_windows_classic, R.string.theme_windows_classic_description,
        HomeColors(0xFF2445AE.toInt(), 0xFFFFFFFF.toInt()),
        0, ScreenHeaders.HIDDEN, 0xFF101117.toInt(),
    ),
    WINDOWS_AERO(
        R.string.theme_windows_aero, R.string.theme_windows_aero_description,
        HomeColors(AERO_BASE_COLOR, DEFAULT_TEXT_COLOR),
        6, ScreenHeaders.HIDDEN, null,
    );

    val usesAero get() = this == WINDOWS_AERO

    // Presets share the regular label and artwork controls; packs remain user-selected.
    val labelPosition get() = TileLabelPosition.BOTTOM_LEFT

    fun matches(store: HomeStore): Boolean {
        val displayedColors = store.colors
        val gradientMatches = if (colors.gradient.enabled) colors.gradient == displayedColors.gradient
        else !displayedColors.gradient.enabled
        val backgroundMatches = when {
            usesAero -> true
            backgroundColor == null -> store.usesSystemWallpaper
            else -> !store.usesSystemWallpaper && store.background.visibleImage == null && store.background.color == backgroundColor
        }
        return colors.tile == displayedColors.tile && colors.text == displayedColors.text &&
            gradientMatches && backgroundMatches && store.tileCornerRadius == cornerRadius &&
            store.tileLabelPosition == labelPosition && store.screenHeaders == headers
    }
}

@Composable
internal fun ThemePicker(store: HomeStore, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.home_theme)) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.home_theme_description))
                for (preset in HomeThemePreset.entries) {
                    RadioOption(
                        stringResource(preset.label), preset.matches(store),
                        description = stringResource(preset.description),
                    ) { store.applyTheme(preset) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
    )
}

@Composable
internal fun ScreenHeaderPicker(headers: ScreenHeaders, onChoose: (ScreenHeaders) -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.screen_headers)) },
        text = {
            Column(Modifier.selectableGroup()) {
                for (mode in ScreenHeaders.entries) {
                    RadioOption(stringResource(mode.label), mode == headers) { onChoose(mode) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
    )
}
