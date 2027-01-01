package io.github.pslyman.stylerunner

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
internal fun NoteFileOptions(choice: NoteFileChoice?, onLink: (NoteFileChoice?) -> Unit) {
    val link = choice?.link
    val newFile = choice?.create == true
    val resolver = LocalContext.current.contentResolver
    var tree by remember { mutableStateOf<Uri?>(null) }
    var denied by remember { mutableStateOf(false) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) tree = it
    }
    MenuAction(
        stringResource(if (link == null) R.string.note_link_file else R.string.note_change_file),
        when {
            link == null -> stringResource(R.string.note_link_description)
            newFile -> stringResource(R.string.note_pending_file, link.name)
            else -> link.name
        },
        opensPage = true,
    ) {
        denied = false
        try {
            folder.launch(link?.tree?.toUri())
        } catch (_: ActivityNotFoundException) {
            denied = true
        }
    }
    if (link != null) {
        TextButton(onClick = { onLink(null) }) {
            Text(stringResource(if (newFile) R.string.note_clear_file else R.string.note_unlink_file))
        }
    }
    if (denied) Text(stringResource(R.string.note_file_unavailable), color = MaterialTheme.colorScheme.error)
    tree?.let { shared ->
        NoteFilePicker(shared, onClose = { tree = null }) { selected ->
            try {
                resolver.takePersistableUriPermission(
                    shared, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                onLink(selected)
            } catch (_: SecurityException) {
                denied = true
            }
            tree = null
        }
    }
}

internal data class NoteFileChoice(val link: NoteFileLink, val create: Boolean = false)

@Composable
private fun NoteFilePicker(tree: Uri, onClose: () -> Unit, onSelect: (NoteFileChoice) -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val root = remember(tree) { DocumentsContract.getTreeDocumentId(tree) }
    var path by remember(tree) { mutableStateOf(listOf(root)) }
    val directory = path.last()
    val entries by key(tree, directory) {
        produceState<Result<List<NoteDirectoryEntry>>?>(null) {
            value = withContext(Dispatchers.IO) { runCatching { resolver.noteDirectory(tree, directory) } }
        }
    }
    val children = entries?.getOrNull()
    val files = remember(children) {
        children?.let {
            val counts = it.groupingBy(NoteDirectoryEntry::name).eachCount()
            it.filter { entry -> entry.directory || (entry.writable && entry.name.isMarkdownName() && counts[entry.name] == 1) }
                .sortedWith(compareBy({ !it.directory }, { it.name.lowercase(Locale.getDefault()) }))
        }
    }
    var naming by remember(tree, directory) { mutableStateOf(false) }
    if (naming && children != null) {
        NameMarkdownFile(children, onClose = { naming = false }) { name ->
            onSelect(NoteFileChoice(NoteFileLink(tree.toString(), directory, name), create = true))
        }
        return
    }
    val goUp = { if (path.size > 1) path = path.dropLast(1) else onClose() }
    AlertDialog(
        onDismissRequest = goUp,
        title = { Text(stringResource(R.string.note_choose_file)) },
        text = {
            val scroll = key(directory) { rememberScrollState() }
            Column(Modifier.verticalScroll(scroll)) {
                if (path.size > 1) MenuAction(stringResource(R.string.note_parent_folder), onClick = goUp)
                when {
                    entries == null -> Text(stringResource(R.string.note_files_loading))
                    files == null -> Text(stringResource(R.string.note_file_unavailable))
                    files.isEmpty() -> Text(stringResource(R.string.note_no_files))
                    else -> for (entry in files) {
                        MenuAction(entry.name, opensPage = entry.directory) {
                            if (entry.directory) path = path + entry.id
                            else onSelect(NoteFileChoice(NoteFileLink(tree.toString(), directory, entry.name)))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { naming = true }, enabled = children != null) {
                Text(stringResource(R.string.note_new_file))
            }
        },
        dismissButton = { CancelButton(onClose) },
    )
}

@Composable
private fun NameMarkdownFile(entries: List<NoteDirectoryEntry>, onClose: () -> Unit, onName: (String) -> Unit) {
    var input by remember { mutableStateOf("") }
    val filename = newMarkdownName(input)
    val exists = filename != null && entries.any { it.name.equals(filename, ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.note_new_file)) },
        text = {
            Column {
                NameField(input, stringResource(R.string.note_file_name_example), stringResource(R.string.note_file_name)) {
                    input = it
                }
                val message = when {
                    exists -> stringResource(R.string.note_file_exists)
                    filename == null && input.isNotBlank() -> stringResource(R.string.note_bad_filename)
                    filename != null -> stringResource(R.string.note_pending_file, filename)
                    else -> stringResource(R.string.note_file_extension)
                }
                Text(message, color = if (exists || (filename == null && input.isNotBlank())) {
                    MaterialTheme.colorScheme.error
                } else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = { filename?.let(onName) }, enabled = filename != null && !exists) {
                Text(stringResource(R.string.note_use_filename))
            }
        },
        dismissButton = { CancelButton(onClose) },
    )
}
