package io.github.pslyman.stylerunner

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.compose.runtime.mutableStateMapOf
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.FileDescriptor
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Base64

data class NoteFileLink(val tree: String, val parentId: String, val name: String) {
    internal fun toJson() = JSONObject().put("tree", tree).put("parent", parentId).put("name", name)
}

internal fun noteFileFromJson(json: JSONObject): NoteFileLink? {
    val tree = json.optString("tree")
    val parent = json.optString("parent")
    val name = json.optString("name")
    return NoteFileLink(tree, parent, name).takeIf {
        val uri = tree.toUri()
        uri.scheme == ContentResolver.SCHEME_CONTENT && DocumentsContract.isTreeUri(uri) &&
            parent.isNotBlank() && name.isMarkdownName()
    }
}

internal data class NoteDirectoryEntry(val id: String, val name: String, val directory: Boolean, val writable: Boolean)

internal fun String.isMarkdownName() = endsWith(".md", ignoreCase = true) || endsWith(".markdown", ignoreCase = true)

internal fun newMarkdownName(input: String): String? {
    val name = input.trim()
    if (name.isEmpty() || name in setOf(".", "..") || name.any { it.isISOControl() || it in """\/:*?"<>|""" }) {
        return null
    }
    val filename = if (name.isMarkdownName()) name else "$name.md"
    return filename.takeIf { it.substringBeforeLast('.').isNotBlank() && it.toByteArray().size <= 255 }
}

internal fun ContentResolver.noteDirectory(tree: Uri, parentId: String): List<NoteDirectoryEntry> {
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
    val projection = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS)
    return query(children, projection, null, null, null)?.use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                val id = cursor.getString(0) ?: continue
                val name = cursor.getString(1) ?: continue
                add(NoteDirectoryEntry(id, name, cursor.getString(2) == Document.MIME_TYPE_DIR,
                    cursor.getInt(3) and Document.FLAG_SUPPORTS_WRITE != 0))
            }
        }
    } ?: throw IOException("Cannot read note directory")
}

internal sealed interface NoteFileState {
    data class Conflict(val latest: String) : NoteFileState
    data object Unavailable : NoteFileState
}

internal enum class NoteSyncAction { MATCH, USE_FILE, WRITE_LOCAL, CONFLICT }

internal enum class NoteCreationError(val message: Int) {
    EXISTS(R.string.note_file_exists),
    UNAVAILABLE(R.string.note_create_failed),
    DOES_NOT_FIT(R.string.tile_does_not_fit),
    TILE_NOT_SAVED(R.string.note_file_created_tile_not_saved),
}

internal fun noteSyncAction(base: String?, local: String, latest: String): NoteSyncAction = when {
    local == latest -> NoteSyncAction.MATCH
    base == null && local.isEmpty() -> NoteSyncAction.USE_FILE
    base == null -> NoteSyncAction.CONFLICT
    noteRevision(local) == base -> NoteSyncAction.USE_FILE
    noteRevision(latest) == base -> NoteSyncAction.WRITE_LOCAL
    else -> NoteSyncAction.CONFLICT
}

internal fun noteRevision(text: String): String =
    Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))

internal class NoteFiles(private val resolver: ContentResolver, private val store: HomeStore) {
    private val states = mutableStateMapOf<String, NoteFileState>()
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val sync = Mutex()
    private var foreground = false

    fun state(note: TileContent.StickyNote): NoteFileState? = states[note.id]

    fun preview(note: TileContent.StickyNote): String =
        (state(note) as? NoteFileState.Conflict)?.latest ?: store.noteText(note.id)

    fun edit(note: TileContent.StickyNote, text: String) {
        store.writeNote(note.id, text)
        if (note.file != null) refreshSoon()
    }

    fun linkChanged(id: String) {
        states.remove(id)
        refreshSoon()
    }

    fun setForeground(active: Boolean) {
        foreground = active
        if (active) refreshSoon()
    }

    fun refreshSoon() { requests.trySend(Unit) }

    suspend fun run(canSync: () -> Boolean) {
        while (true) {
            val requested = if (foreground && store.linkedNotes().any()) {
                withTimeoutOrNull(1500) { requests.receive() }
            } else requests.receive()
            if (requested != null) delay(350) // Persist local edits immediately; group file writes while typing.
            sync.withLock {
                if (canSync()) store.linkedNotes().toList().forEach { refresh(it) }
            }
        }
    }

    suspend fun <T> duringConfiguration(action: suspend () -> T): T = sync.withLock { action() }

    suspend fun createForTile(
        pageId: String, tile: Tile, target: NoteFileLink, replace: Boolean,
    ): NoteCreationError? = sync.withLock {
        val page = store.pages.find { it.id == pageId }
        if (page?.withTile(tile, replace) == null) return@withLock NoteCreationError.DOES_NOT_FIT
        val note = tile.content as TileContent.StickyNote
        if (store.noteText(note.id).toByteArray().size > MAX_NOTE_BYTES) {
            return@withLock NoteCreationError.UNAVAILABLE
        }
        // Saving is already confirmed. Finish linking even if Android closes the options dialog.
        withContext(NonCancellable) {
            val link = try {
                withContext(Dispatchers.IO) { createDocument(target) }
                    ?: return@withContext NoteCreationError.EXISTS
            } catch (_: IOException) {
                return@withContext NoteCreationError.UNAVAILABLE
            } catch (_: SecurityException) {
                return@withContext NoteCreationError.UNAVAILABLE
            } catch (_: IllegalArgumentException) {
                return@withContext NoteCreationError.UNAVAILABLE
            } catch (_: UnsupportedOperationException) {
                return@withContext NoteCreationError.UNAVAILABLE
            }
            // The new file starts empty. The usual sync writes the draft unless someone has since edited the file.
            val linkedTile = tile.copy(content = note.copy(file = link))
            if (store.putTile(pageId, linkedTile, replace, initialNoteRevision = noteRevision(""))) null
            else NoteCreationError.TILE_NOT_SAVED
        }
    }

    suspend fun resolve(note: TileContent.StickyNote, shown: String, keepLocal: Boolean) {
        sync.withLock {
            if (!stillLinked(note) || state(note) != NoteFileState.Conflict(shown)) return@withLock
            val link = checkNotNull(note.file)
            val latest = access(note) { read(link) } ?: return@withLock
            if (!stillLinked(note)) return@withLock
            when {
                latest != shown -> states[note.id] = NoteFileState.Conflict(latest)
                keepLocal -> push(note, latest, store.noteText(note.id))
                else -> accepted(note, latest, latest)
            }
        }
    }

    private suspend fun refresh(note: TileContent.StickyNote) {
        val link = checkNotNull(note.file)
        val latest = access(note) { read(link) } ?: return
        if (!stillLinked(note)) return
        val local = store.noteText(note.id)
        val base = store.noteRevision(note.id)
        if (state(note) is NoteFileState.Conflict && latest != local) {
            states[note.id] = NoteFileState.Conflict(latest)
            return
        }
        when (noteSyncAction(base, local, latest)) {
            NoteSyncAction.MATCH -> if (base == null || state(note) != null || noteRevision(latest) != base) {
                accepted(note, latest, local)
            }
            NoteSyncAction.USE_FILE -> accepted(note, latest, latest)
            NoteSyncAction.WRITE_LOCAL -> push(note, latest, local)
            NoteSyncAction.CONFLICT -> states[note.id] = NoteFileState.Conflict(latest)
        }
    }

    private suspend fun push(note: TileContent.StickyNote, expected: String, desired: String) {
        // Finish recording the file version even if the editor closes while the write is in progress.
        withContext(NonCancellable) {
            val updated = access(note) { write(checkNotNull(note.file), expected, desired) } ?: return@withContext
            if (!stillLinked(note)) return@withContext
            if (updated == desired) accepted(note, updated, store.noteText(note.id))
            else states[note.id] = NoteFileState.Conflict(updated)
        }
    }

    private fun accepted(note: TileContent.StickyNote, base: String, draft: String) {
        store.recordNoteSync(note.id, noteRevision(base), draft)
        states.remove(note.id)
    }

    private fun stillLinked(note: TileContent.StickyNote) = store.linkedNotes().any { it == note }

    private suspend fun access(note: TileContent.StickyNote, action: () -> String): String? {
        try {
            return withContext(Dispatchers.IO) { action() }
        } catch (_: IOException) {
            // Keep the cached text and any draft when a provider is unavailable.
        } catch (_: ErrnoException) {
        } catch (_: SecurityException) {
        } catch (_: IllegalArgumentException) {
        }
        if (stillLinked(note)) states[note.id] = NoteFileState.Unavailable
        return null
    }

    private fun document(link: NoteFileLink): Uri {
        val tree = link.tree.toUri()
        // Resolve by name so an editor that replaces the file on save can give it a new document ID.
        val entry = resolver.noteDirectory(tree, link.parentId).singleOrNull { !it.directory && it.name == link.name }
            ?: throw IOException("Cannot find linked note")
        return DocumentsContract.buildDocumentUriUsingTree(tree, entry.id)
    }

    private fun createDocument(target: NoteFileLink): NoteFileLink? {
        val tree = target.tree.toUri()
        if (resolver.noteDirectory(tree, target.parentId).any { it.name.equals(target.name, ignoreCase = true) }) {
            return null
        }
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, target.parentId)
        val uri = DocumentsContract.createDocument(resolver, parent, "text/markdown", target.name)
            ?: throw IOException("Cannot create Markdown file")
        // A provider may adjust the name, for example if a file was created after the directory check.
        val name = resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }?.takeIf { it.isMarkdownName() } ?: throw IOException("Cannot find the created Markdown file")
        return target.copy(name = name)
    }

    private fun read(link: NoteFileLink): String = resolver.openInputStream(document(link))?.use { input ->
        readMarkdown { input.read(it) }
    } ?: throw IOException("Cannot open linked note")

    private fun write(link: NoteFileLink, expected: String, desired: String): String {
        val bytes = desired.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_NOTE_BYTES) throw IOException("Linked note is too large")
        val uri = document(link)
        val handle = resolver.openFileDescriptor(uri, "rw") ?: throw IOException("Cannot write linked note")
        handle.use {
            val fd = it.fileDescriptor
            // Compare on the same handle before touching bytes; also check the directory again after closing.
            val current = readMarkdown { buffer -> Os.read(fd, buffer, 0, buffer.size) }
            if (current == expected) writeMarkdown(fd, bytes)
        }
        return read(link)
    }
}

private const val MAX_NOTE_BYTES = 1024 * 1024

private fun readMarkdown(read: (ByteArray) -> Int): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val size = read(buffer)
        if (size <= 0) break
        if (size > MAX_NOTE_BYTES - output.size()) throw IOException("Linked note is too large")
        output.write(buffer, 0, size)
    }
    return Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(output.toByteArray())).toString()
}

private fun writeMarkdown(fd: FileDescriptor, bytes: ByteArray) {
    Os.lseek(fd, 0, OsConstants.SEEK_SET)
    var offset = 0
    while (offset < bytes.size) {
        val written = Os.write(fd, bytes, offset, bytes.size - offset)
        if (written <= 0) throw IOException("Cannot finish writing linked note")
        offset += written
    }
    Os.ftruncate(fd, bytes.size.toLong())
    Os.fsync(fd)
}
