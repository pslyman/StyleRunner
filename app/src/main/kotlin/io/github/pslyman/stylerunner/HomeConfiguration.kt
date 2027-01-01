package io.github.pslyman.stylerunner

import android.content.ContentResolver
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val MANIFEST = "config.json"
private const val FORMAT_VERSION = 2
private const val MAX_CONFIG_BYTES = 64 * 1024 * 1024
private const val MAX_MANIFEST_BYTES = 4 * 1024 * 1024
private const val MAX_IMAGE_BYTES = 28 * 1024 * 1024
private val artworkPath = Regex("appearance/([0-9a-f-]{36})\\.png")

private val integerSettings = setOf(
    "tileCornerRadius", "backgroundColor", "noteFontScale", "appLabelFontScale", "tileColor",
    "textColor", "tileGradientStart", "tileGradientEnd",
    "aeroGlassStrength", "aeroCustomAccent",
) + MotionAnimation.entries.map(MotionAnimation::preferenceKey)
private val booleanSettings = setOf(
    "showScreenHeaders", "drawerGrid", "drawerKeyboard", "drawerListIcons", "drawerSearchHidden",
    "bendTiles", "returnToTile", "tileGradient",
    "backgroundUsesImage", "aeroEnabled", "compactHomeMargins",
)
private val mapSettings = setOf("aliases", "customIcons", "packedIcons", "hiddenApps")
private val stringSettings = setOf("iconPack", "iconPackScope", "backgroundImage", "tileLabelPosition", "tileLaunch", "screenHeaders") +
    HomeGesture.entries.flatMap { listOf("gesture.${it.name}", "gesture.${it.name}.app") }

internal class HomeConfiguration(
    private val resolver: ContentResolver,
    private val preferences: SharedPreferences,
    private val images: AppearanceImages,
) {
    fun export(uri: Uri, portablePages: List<HomePage>) {
        val snapshot = preferences.all
        val settings = JSONObject()
        for (key in integerSettings + booleanSettings + mapSettings + stringSettings) {
            snapshot[key]?.let { settings.put(key, it) }
        }
        val notes = JSONObject()
        for (note in portablePages.flatMap { it.tiles }.mapNotNull { it.content as? TileContent.StickyNote }) {
            notes.put(note.id, snapshot["note.${note.id}"] as? String ?: "")
        }
        val manifest = JSONObject()
            .put("version", FORMAT_VERSION)
            .put("pages", pagesToJson(portablePages.withoutNoteFiles()))
            .put("settings", settings)
            .put("notes", notes)
            .put("localBackground", "localWallpaperId" in snapshot)
            .toString().toByteArray()
        require(manifest.size <= MAX_MANIFEST_BYTES)
        var remaining = MAX_CONFIG_BYTES - manifest.size
        val output = resolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot open configuration")
        ZipOutputStream(output.buffered()).use { archive ->
            archive.putNextEntry(ZipEntry(MANIFEST))
            archive.write(manifest)
            archive.closeEntry()
            for (id in imageIds(settings)) {
                val source = images.open(id) ?: throw IOException("Missing appearance image")
                val data = source.use { it.readLimited(minOf(MAX_IMAGE_BYTES, remaining)) }
                remaining -= data.size
                archive.putNextEntry(ZipEntry("appearance/$id.png"))
                archive.write(data)
                archive.closeEntry()
            }
        }
    }

    fun import(uri: Uri) {
        val artwork = mutableMapOf<String, String>()
        var installed = false
        try {
            val manifest = readArchive(uri, artwork)
            require(manifest.getInt("version") in 1..FORMAT_VERSION)
            val pages = pagesFromJson(manifest.getJSONArray("pages")).withoutNoteFiles()
            validatePages(pages)
            val notes = manifest.getJSONObject("notes")
            val settings = manifest.getJSONObject("settings")
            require(artwork.keys == imageIds(settings))
            val old = preferences.all
            val oldImages = listOfNotNull(old["backgroundImage"] as? String) +
                JSONObject(old["customIcons"] as? String ?: "{}").stringValues().values

            val editor = preferences.edit().clear()
                .putBoolean("notesMigrated", true)
                .putString("pages", pagesToJson(pages).toString())
            for (key in integerSettings) if (settings.has(key)) {
                editor.putInt(key, settings.get(key) as? Int ?: throw JSONException(key))
            }
            for (key in booleanSettings) if (settings.has(key)) {
                editor.putBoolean(key, settings.get(key) as? Boolean ?: throw JSONException(key))
            }
            for (key in mapSettings) if (settings.has(key)) {
                val values = JSONObject(settings.strictString(key)).stringValues()
                editor.putString(key, JSONObject(if (key == "customIcons") values.mapValues { artwork.getValue(it.value) } else values).toString())
            }
            for (key in stringSettings) if (settings.has(key)) {
                val value = settings.strictString(key)
                editor.putString(key, if (key == "backgroundImage") artwork.getValue(value) else value)
            }
            if (manifest.getBoolean("localBackground")) editor.putInt("localWallpaperId", images.systemWallpaperId())
            for (note in pages.flatMap { it.tiles }.mapNotNull { it.content as? TileContent.StickyNote }) {
                editor.putString("note.${note.id}", notes.strictString(note.id))
            }
            if (!editor.commit()) {
                // SharedPreferences updates its in-memory map even when the disk write fails.
                restorePreferences(old)
                throw IOException("Cannot save configuration")
            }
            installed = true
            oldImages.forEach(images::remove)
        } finally {
            if (!installed) artwork.values.forEach(images::remove)
        }
    }

    private fun readArchive(uri: Uri, artwork: MutableMap<String, String>): JSONObject {
        val input = resolver.openInputStream(uri) ?: throw IOException("Cannot open configuration")
        var manifest: JSONObject? = null
        var remaining = MAX_CONFIG_BYTES
        ZipInputStream(input.buffered()).use { archive ->
            while (true) {
                val entry = archive.nextEntry ?: break
                if (entry.name == MANIFEST) {
                    require(manifest == null)
                    val data = archive.readLimited(minOf(MAX_MANIFEST_BYTES, remaining))
                    remaining -= data.size
                    manifest = JSONObject(data.toString(Charsets.UTF_8))
                } else {
                    val id = artworkPath.matchEntire(entry.name)?.groupValues?.get(1)
                    require(id != null && id !in artwork)
                    val data = archive.readLimited(minOf(MAX_IMAGE_BYTES, remaining))
                    remaining -= data.size
                    artwork[id] = images.restore(data)
                }
                archive.closeEntry()
            }
        }
        return requireNotNull(manifest)
    }

    private fun restorePreferences(snapshot: Map<String, *>) = preferences.edit(commit = true) {
        clear()
        for ((key, value) in snapshot) when (value) {
            is Boolean -> putBoolean(key, value)
            is Int -> putInt(key, value)
            is String -> putString(key, value)
        }
    }
}

private fun List<HomePage>.withoutNoteFiles() = map { page ->
    page.copy(tiles = page.tiles.map { tile ->
        val note = tile.content as? TileContent.StickyNote
        if (note?.file == null) tile else tile.copy(content = note.copy(file = null))
    })
}

private fun JSONObject.strictString(key: String) = get(key) as? String ?: throw JSONException(key)

private fun JSONObject.stringValues() = keys().asSequence().associateWith(::strictString)

private fun imageIds(settings: JSONObject) = buildSet {
    if (settings.has("backgroundImage")) add(settings.strictString("backgroundImage"))
    if (settings.has("customIcons")) addAll(JSONObject(settings.strictString("customIcons")).stringValues().values)
}

private fun InputStream.readLimited(limit: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val count = read(buffer)
        if (count < 0) return output.toByteArray()
        require(count <= limit - output.size()) { "Configuration exceeds size limit" }
        output.write(buffer, 0, count)
    }
}

private fun validatePages(pages: List<HomePage>) {
    require(pages.count { it.id == START_PAGE_ID } == 1)
    require(pages.distinctBy(HomePage::id).size == pages.size)
    val noteIds = mutableSetOf<String>()
    for (page in pages) {
        require(page.id.isNotBlank() && page.number in 1 until Int.MAX_VALUE && page.columns in 2..5)
        require(page.rowCount == null || page.rowCount in 1..10_000)
        val occupied = mutableSetOf<Cell>()
        for (tile in page.tiles) {
            require(tile.cell.row in 0..10_000 && tile.cell.column in 0 until page.columns &&
                tile.columns in 1..page.columns && tile.rows in 1..512 &&
                tile.right <= page.columns && tile.bottom <= (page.rowCount ?: 10_001))
            for (row in tile.cell.row until tile.bottom) for (column in tile.cell.column until tile.right) {
                require(occupied.add(Cell(column, row)))
            }
            when (val item = tile.content) {
                is TileContent.StickyNote -> require(item.id.isNotBlank() && noteIds.add(item.id))
                is TileContent.Widget -> require(item.widgetId == 0)
                is TileContent.Folder -> require(item.name.isNotBlank() &&
                    item.apps.distinctBy(FolderApp::component).size == item.apps.size)
                else -> Unit
            }
        }
    }
}
