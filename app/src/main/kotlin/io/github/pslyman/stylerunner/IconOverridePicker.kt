package io.github.pslyman.stylerunner

import android.graphics.drawable.Drawable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun rememberPackedIcon(encodedIcon: String?): Drawable? {
    val icon = encodedIcon?.let(PackedIcon::decode) ?: return null
    val packs = LocalAppearanceStore.current.iconPacks
    val resources = LocalResources.current
    val drawable by produceState<Drawable?>(null, packs, icon, resources) {
        value = withContext(Dispatchers.IO) { packs.getIcon(icon) }
    }
    return drawable
}

@Composable
internal fun IconOverridePicker(packs: IconPacks, onClose: () -> Unit, onSelect: (PackedIcon) -> Unit) {
    var choice by remember { mutableStateOf<IconPackChoice?>(null) }
    val selected = choice
    if (selected == null) {
        val installed by produceState<List<IconPackChoice>?>(null, packs) {
            value = withContext(Dispatchers.IO) { packs.installed() }
        }
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.icon_pack)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val choices = installed
                    when {
                        choices == null -> Text(stringResource(R.string.loading_choices))
                        choices.isEmpty() -> Text(stringResource(R.string.no_icon_packs))
                        else -> for (pack in choices) MenuAction(pack.label) { choice = pack }
                    }
                }
            },
            confirmButton = { CancelButton(onClose) },
        )
    } else {
        val catalog by produceState<Pair<IconPack?, List<String>>?>(null, selected) {
            value = withContext(Dispatchers.IO) {
                val pack = packs.load(selected.packageName)
                pack to pack?.iconNames().orEmpty()
            }
        }
        var query by remember(selected) { mutableStateOf("") }
        val icons = remember(catalog, query) {
            catalog?.second.orEmpty().filter { it.contains(query.trim(), ignoreCase = true) }
        }
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(selected.label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        query, { query = it }, Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.search_icons)) }, singleLine = true,
                    )
                    if (catalog == null || icons.isEmpty()) {
                        Text(stringResource(if (catalog == null) R.string.loading_choices else R.string.no_pack_icons))
                    } else {
                        LazyVerticalGrid(GridCells.Adaptive(64.dp), Modifier.heightIn(max = 330.dp)) {
                            items(icons, key = { it }) { name ->
                                val icon by produceState<Drawable?>(null, catalog, name) {
                                    value = withContext(Dispatchers.IO) { catalog?.first?.getIcon(name) }
                                }
                                Column(
                                    Modifier.clickable(enabled = icon != null, role = Role.Button) {
                                        onSelect(PackedIcon(selected.packageName, name))
                                    }.padding(4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    AppIcon(icon, name, Modifier.size(40.dp))
                                    Text(
                                        name, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { CancelButton { choice = null } },
        )
    }
}
