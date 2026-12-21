package io.github.pslyman.stylerunner

import android.content.ComponentName
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal val LocalAppearanceStore = compositionLocalOf<HomeStore> { error("Missing Home appearance store") }

internal fun TextStyle.scaledBy(percent: Int): TextStyle {
    val scale = percent / 100f
    return copy(fontSize = fontSize * scale, lineHeight = lineHeight * scale)
}

@Composable
internal fun FontSizeEditor(sizes: FontSizes, onSave: (FontSizes) -> Unit, onClose: () -> Unit) {
    var notes by rememberSaveable { mutableIntStateOf(sizes.notes) }
    var appLabels by rememberSaveable { mutableIntStateOf(sizes.appLabels) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.font_sizes)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                FontSizeOption(
                    stringResource(R.string.note_font_size), notes, stringResource(R.string.note_placeholder),
                    MaterialTheme.typography.bodySmall, onChange = { notes = it },
                )
                FontSizeOption(
                    stringResource(R.string.app_label_font_size), appLabels, stringResource(R.string.all_apps),
                    MaterialTheme.typography.labelMedium, onChange = { appLabels = it },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(FontSizes(notes, appLabels)); onClose() }) {
                Text(stringResource(R.string.save_tile))
            }
        },
        dismissButton = { CancelButton(onClose) },
    )
}

@Composable
private fun FontSizeOption(label: String, size: Int, preview: String, style: TextStyle, onChange: (Int) -> Unit) {
    Column {
        Text(stringResource(R.string.font_size_percent, label, size), style = MaterialTheme.typography.titleSmall)
        Slider(
            value = size.toFloat(), onValueChange = { onChange(it.roundToInt()) },
            modifier = Modifier.semantics { contentDescription = label }, valueRange = 75f..150f, steps = 14,
        )
        Text(preview, style = style.scaledBy(size))
    }
}

@Composable
internal fun HomeBackdrop(background: HomeBackground, images: AppearanceImages, modifier: Modifier) {
    val id = background.visibleImage
    val bitmap by produceState<Bitmap?>(null, images, id) {
        value = if (id == null) null else withContext(Dispatchers.IO) { images.load(id) }
    }
    Box(modifier.background(Color(background.color))) {
        if (id != null) {
            bitmap?.let {
                Image(it.asImageBitmap(), contentDescription = null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            }
        }
    }
}

@Composable
internal fun BackgroundEditor(store: HomeStore, onPickImage: () -> Unit, onClose: () -> Unit) {
    var choosingColor by rememberSaveable { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val background = store.background
    if (choosingColor) {
        ColorPicker(
            title = stringResource(R.string.solid_background_color),
            current = background.color,
            fallback = DEFAULT_BACKGROUND_COLOR,
            resetLabel = stringResource(R.string.default_color),
            presets = listOf(0xFF000000.toInt(), DEFAULT_BACKGROUND_COLOR, 0xFF303030.toInt(), 0xFF2262B3.toInt(), DEFAULT_TEXT_COLOR),
            onClose = { choosingColor = false },
            onSave = {
                store.setBackgroundColor(it ?: DEFAULT_BACKGROUND_COLOR)
                choosingColor = false
            },
        )
    } else {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.home_background)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    HomeBackdrop(background, store.images, Modifier.fillMaxWidth().height(120.dp))
                    MenuAction(
                        stringResource(if (store.usesSystemWallpaper) R.string.use_local_background else R.string.use_system_wallpaper),
                        enabled = !applying,
                    ) {
                        if (store.usesSystemWallpaper) store.useLocalBackground() else store.useSystemWallpaper()
                    }
                    MenuAction(
                        stringResource(R.string.choose_background_image), opensPage = true,
                        enabled = !store.importingImage && !applying, onClick = onPickImage,
                    )
                    ColorOption(
                        stringResource(R.string.solid_background_color), background.color, enabled = !store.importingImage && !applying,
                    ) { choosingColor = true }
                    if (background.image != null && !background.useImage) {
                        MenuAction(
                            stringResource(R.string.use_saved_background_image),
                            enabled = !store.importingImage && !applying,
                            onClick = store::useSavedBackgroundImage,
                        )
                    }
                    MenuAction(
                        stringResource(R.string.apply_system_wallpaper),
                        description = stringResource(R.string.apply_system_wallpaper_description),
                        enabled = !store.importingImage && !applying,
                    ) {
                        applying = true
                        scope.launch {
                            try {
                                val applied = withContext(Dispatchers.IO) { store.images.applySystemWallpaper(background) }
                                if (applied) store.useSystemWallpaper()
                                val result = if (applied) R.string.wallpaper_applied else R.string.wallpaper_failed
                                Toast.makeText(context, result, Toast.LENGTH_SHORT).show()
                            } finally {
                                applying = false
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
        )
    }
}

@Composable
internal fun AppIconOptions(component: ComponentName, entry: AppEntry?, label: String) {
    val store = LocalAppearanceStore.current
    val icon = rememberAppIcon(entry, component)
    var choosing by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AppIcon(icon, label, Modifier.size(36.dp))
        TextButton(onClick = { choosing = true }) {
            Text(stringResource(R.string.choose_app_icon))
        }
    }
    val key = component.flattenToString()
    if (key in store.customIcons || key in store.packedIcons) {
        TextButton(onClick = { store.setAppIcon(component, null) }) {
            Text(stringResource(R.string.restore_app_icon))
        }
    }
    ToggleOption(stringResource(R.string.hide_from_drawer), key in store.hiddenApps) { hidden ->
        store.setAppHidden(key, label.takeIf { hidden })
    }
    if (choosing) IconOverridePicker(store.iconPacks, onClose = { choosing = false }) { selected ->
        store.setAppIcon(component, selected)
        choosing = false
    }
}

@Composable
internal fun TileCornerEditor(store: HomeStore, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.tile_corners)) },
        text = {
            Column {
                Box(
                    Modifier.size(72.dp).background(
                        Color(store.colors.tile),
                        RoundedCornerShape(store.tileCornerRadius.dp),
                    ),
                )
                Text(stringResource(R.string.corner_radius_dp, store.tileCornerRadius))
                Slider(
                    store.tileCornerRadius.toFloat(), onValueChange = { store.setTileCornerRadius(it.roundToInt()) },
                    valueRange = 0f..32f, steps = 15,
                )
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
    )
}

@Composable
internal fun HiddenAppsEditor(store: HomeStore, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.hidden_apps)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (store.hiddenApps.isEmpty()) Text(stringResource(R.string.no_hidden_apps))
                for ((component, originalLabel) in store.hiddenApps.entries.sortedBy { it.value }) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(store.aliases[component] ?: originalLabel, Modifier.weight(1f))
                        TextButton(onClick = { store.setAppHidden(component, null) }) {
                            Text(stringResource(R.string.unhide_app))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.done)) } },
    )
}
