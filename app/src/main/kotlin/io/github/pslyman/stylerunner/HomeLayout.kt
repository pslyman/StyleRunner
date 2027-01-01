package io.github.pslyman.stylerunner

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntOffset
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs

internal const val START_PAGE_ID = "start"
internal const val DEFAULT_TILE_COLOR = 0xFF12645B.toInt()
internal const val DEFAULT_TEXT_COLOR = 0xFFF0ECEC.toInt()
internal const val DEFAULT_BACKGROUND_COLOR = 0xFF0E1012.toInt()

data class Cell(val column: Int, val row: Int)

data class GridRegion(val cell: Cell, val columns: Int = 1, val rows: Int = 1) {
    val right get() = cell.column + columns
    val bottom get() = cell.row + rows

    fun covers(column: Int, row: Int) =
        column in cell.column until right && row in cell.row until bottom

    fun overlaps(other: GridRegion) =
        cell.column < other.right && right > other.cell.column &&
            cell.row < other.bottom && bottom > other.cell.row

    companion object {
        fun between(start: Cell, end: Cell) = GridRegion(
            Cell(minOf(start.column, end.column), minOf(start.row, end.row)),
            abs(start.column - end.column) + 1,
            abs(start.row - end.row) + 1,
        )
    }
}

internal data class TileDrop(
    val sourceId: String,
    val tile: Tile,
    val pageId: String,
    val cell: Cell,
    val swap: Tile? = null,
    val swapCell: Cell = tile.cell,
) {
    fun placements(): List<TileDrop> {
        val larger = swap ?: return listOf(this)
        if (sourceId != pageId || tile.columns > larger.columns || tile.rows > larger.rows ||
            (tile.columns == larger.columns && tile.rows == larger.rows)
        ) {
            return listOf(copy(cell = larger.cell))
        }

        val column = cell.column.coerceIn(larger.cell.column, larger.right - tile.columns)
        val row = cell.row.coerceIn(larger.cell.row, larger.bottom - tile.rows)
        val insertions = buildList {
            if (tile.rows < larger.rows) {
                add(copy(
                    cell = Cell(column, larger.cell.row),
                    swapCell = larger.cell.copy(row = larger.cell.row + tile.rows),
                ))
                add(copy(
                    cell = Cell(column, larger.bottom - tile.rows),
                    swapCell = larger.cell.copy(row = larger.cell.row - tile.rows),
                ))
            }
            if (tile.columns < larger.columns) {
                add(copy(
                    cell = Cell(larger.cell.column, row),
                    swapCell = larger.cell.copy(column = larger.cell.column + tile.columns),
                ))
                add(copy(
                    cell = Cell(larger.right - tile.columns, row),
                    swapCell = larger.cell.copy(column = larger.cell.column - tile.columns),
                ))
            }
        }
        val nearest = insertions.minOf { it.cell.distanceTo(cell) }
        // Stay at the edge the user aimed for. At a corner, favor shifting into the space they freed.
        return insertions.filter { it.cell.distanceTo(cell) == nearest }.sortedWith(
            compareByDescending<TileDrop> { larger.region.copy(cell = it.swapCell).overlaps(tile.region) }
                .thenBy { it.swapCell.distanceTo(larger.cell) },
        )
    }

    fun place(source: HomePage, destination: HomePage): Pair<HomePage, HomePage>? {
        if (source.id != sourceId || destination.id != pageId || tile !in source.tiles) return null
        val samePage = source.id == destination.id
        if (swap == null && samePage) {
            val updated = source.movingTile(tile.cell, cell) ?: return null
            return updated to updated
        }
        val moved = tile.copy(cell = cell)
        if (swap != null && (swap !in destination.tiles || !moved.overlaps(swap) || (samePage && swap == tile))) {
            return null
        }

        val emptySource = source.copy(tiles = source.tiles - tile)
        val target = if (samePage) emptySource else destination
        val emptyTarget = if (swap == null) target else target.copy(tiles = target.tiles - swap)
        val placed = emptyTarget.withTile(moved) ?: return null
        val returnPage = if (samePage) placed else emptySource
        // On the same page, the second placement also checks the first tile's new footprint.
        val returned = if (swap == null) returnPage else returnPage.withTile(swap.copy(cell = swapCell)) ?: return null
        return returned to if (samePage) returned else placed
    }
}

private fun Cell.distanceTo(other: Cell) = abs(column - other.column) + abs(row - other.row)

sealed interface TileContent {
    data class Shortcut(
        val component: ComponentName,
        val label: String,
        val showLabel: Boolean,
        val showIcon: Boolean = true,
    ) : TileContent {
        init {
            require(showIcon || showLabel)
        }
    }

    data class Widget(
        val widgetId: Int,
        val label: String,
        val zeroPadding: Boolean,
        val launchAppOnTap: Boolean = false,
        val provider: ComponentName? = null,
    ) : TileContent

    data class StickyNote(val id: String, val file: NoteFileLink? = null) : TileContent
    data object ClockDate : TileContent

    data class Folder(
        val name: String,
        val apps: List<FolderApp>,
        val packedIcon: String? = null,
        val preview: FolderPreview = FolderPreview.ICON_OR_LABEL,
    ) : TileContent

    data object AllApps : TileContent
}

data class FolderApp(val component: ComponentName, val label: String)

enum class FolderPreview(val label: Int) {
    ICON_OR_LABEL(R.string.folder_preview_icon),
    CASCADE(R.string.folder_preview_cascade),
    CAROUSEL(R.string.folder_preview_carousel),
}

internal val widgetOffsetRange = -32..32

data class Tile(
    val cell: Cell,
    val content: TileContent,
    val columns: Int = 1,
    val rows: Int = 1,
    val backgroundColor: Int? = null,
    val textColor: Int? = null,
    val aeroAccent: Boolean = false,
    val widgetOffset: IntOffset = IntOffset.Zero,
) {
    val region = GridRegion(cell, columns, rows)
    val right get() = region.right
    val bottom get() = region.bottom
    fun covers(column: Int, row: Int) = region.covers(column, row)
    fun overlaps(other: Tile) = region.overlaps(other.region)
}

data class HomePage(
    val id: String,
    val number: Int,
    val columns: Int = 4,
    val tiles: List<Tile> = emptyList(),
    val name: String? = null,
    val rowCount: Int? = null,
) {
    val occupiedRows get() = tiles.maxOfOrNull(Tile::bottom) ?: 0

    fun canPlace(tile: Tile) = canPlace(tile.region, replacing = tile.cell)

    fun canPlace(region: GridRegion, replacing: Cell? = null) =
        region.columns > 0 && region.rows > 0 && region.cell.column >= 0 && region.cell.row >= 0 &&
            region.right <= columns && (rowCount == null || region.bottom <= rowCount) &&
            tiles.none { it.cell != replacing && it.region.overlaps(region) }

    fun maxWidthAt(cell: Cell) =
        (cell.column until columns).takeWhile { column ->
            tiles.none { it.covers(column, cell.row) }
        }.size

    fun withTile(tile: Tile, replace: Boolean = false): HomePage? {
        val original = tiles.find { it.cell == tile.cell }
        if (replace && original == null) return null
        if (!canPlace(tile.region, replacing = tile.cell.takeIf { replace })) return null
        val updated = if (replace) tiles.map { if (it.cell == tile.cell) tile else it } else tiles + tile
        return copy(tiles = updated)
    }

    fun movingTile(from: Cell, to: Cell): HomePage? {
        val tile = tiles.find { it.cell == from } ?: return null
        val moved = tile.copy(cell = to)
        if (!canPlace(moved.region, replacing = from)) return null
        return copy(tiles = tiles.map { if (it.cell == from) moved else it })
    }

    fun addingTiles(first: Tile, rest: List<TileContent>): HomePage? {
        val start = withTile(first) ?: return null
        val lastRow = rowCount ?: (maxOf(occupiedRows, first.bottom) + rest.size / columns + 1)
        val vacant = (0 until lastRow).asSequence().flatMap { row ->
            (0 until columns).asSequence().filter { column ->
                start.tiles.none { it.covers(column, row) }
            }.map { column -> Cell(column, row) }
        }.take(rest.size).toList()
        if (vacant.size != rest.size) return null
        return copy(tiles = start.tiles + vacant.zip(rest) { cell, content -> Tile(cell, content) })
    }

    fun removingRow(row: Int, total: Int): Pair<HomePage, List<Tile>>? {
        val count = rowCount ?: maxOf(total, occupiedRows)
        if (count <= 1 || row !in 0 until count) return null
        val (removed, kept) = tiles.partition { row in it.cell.row until it.bottom }
        return copy(
            rowCount = count - 1,
            tiles = kept.map { if (it.cell.row > row) it.copy(cell = it.cell.copy(row = it.cell.row - 1)) else it },
        ) to removed
    }

    fun withColumns(newColumns: Int): HomePage? {
        if (tiles.any { it.columns > newColumns }) return null
        val (fits, overflow) = tiles.partition { it.right <= newColumns }
        val placed = fits.toMutableList()
        for (tile in overflow.sortedWith(compareBy({ it.cell.row }, { it.cell.column }))) {
            // A row after the last placed tile is always empty.
            val lastRow = placed.maxOfOrNull(Tile::bottom) ?: 0
            val newTile = (0..lastRow).asSequence().flatMap { row ->
                (0..newColumns - tile.columns).asSequence().map { column ->
                    tile.copy(cell = Cell(column, row))
                }
            }.first { candidate -> placed.none(candidate::overlaps) }
            placed.add(newTile)
        }
        val rows = rowCount?.let { maxOf(it, placed.maxOfOrNull(Tile::bottom) ?: 0) }
        return copy(columns = newColumns, tiles = placed, rowCount = rows)
    }
}

class HomeStore(context: Context) {
    private val preferences = context.getSharedPreferences("home", Context.MODE_PRIVATE).apply {
        if (!getBoolean("notesMigrated", false)) {
            val oldNotes = context.getSharedPreferences("notes", Context.MODE_PRIVATE).all
            edit {
                for ((id, text) in oldNotes) if (text is String) putString("note.$id", text)
                putBoolean("notesMigrated", true)
            }
        }
    }
    private val noteStates = mutableMapOf<String, MutableState<String>>()
    internal val images = AppearanceImages(context.applicationContext)
    internal val iconPacks = IconPacks(context.packageManager)
    internal val configuration = HomeConfiguration(context.contentResolver, preferences, images)
    internal val noteFiles = NoteFiles(context.contentResolver, this)
    var pages by mutableStateOf(
        load() ?: listOf(HomePage(START_PAGE_ID, 1, tiles = listOf(Tile(Cell(0, 0), TileContent.AllApps)))),
    )
        private set
    var aliases by mutableStateOf(loadStringMap("aliases"))
        private set
    internal var customIcons by mutableStateOf(loadStringMap("customIcons"))
        private set
    internal var packedIcons by mutableStateOf(loadStringMap("packedIcons"))
        private set
    internal var hiddenApps by mutableStateOf(loadStringMap("hiddenApps"))
        private set
    internal var gestures by mutableStateOf(HomeGesture.entries.associateWith { gesture ->
        val key = "gesture.${gesture.name}"
        val action = GestureAction.entries.find { it.name == preferences.getString(key, null) } ?: gesture.defaultAction
        val target = preferences.getString("$key.app", null)?.let(ComponentName::unflattenFromString)
        if (action == GestureAction.APP && target == null) GestureBinding(gesture.defaultAction)
        else GestureBinding(action, target.takeIf { action == GestureAction.APP })
    })
        private set
    internal var tileCornerRadius by mutableIntStateOf(preferences.getInt("tileCornerRadius", 0).coerceIn(0, 32))
        private set
    internal var compactHomeMargins by mutableStateOf(preferences.getBoolean("compactHomeMargins", false))
        private set
    internal var iconPackPackage by mutableStateOf(preferences.getString("iconPack", null))
        private set
    internal var iconPackScope by mutableStateOf(
        IconPackScope.entries.firstOrNull { it.name == preferences.getString("iconPackScope", null) }
            ?: IconPackScope.EVERYWHERE,
    )
        private set
    internal var background by mutableStateOf(
        HomeBackground(
            preferences.getInt("backgroundColor", DEFAULT_BACKGROUND_COLOR),
            preferences.getString("backgroundImage", null),
            useImage = preferences.getBoolean("backgroundUsesImage", true),
        ),
    )
        private set
    private var localWallpaperId by mutableStateOf(
        if (preferences.contains("localWallpaperId")) preferences.getInt("localWallpaperId", -1) else null,
    )
    internal val usesSystemWallpaper get() = localWallpaperId == null
    internal var aero by mutableStateOf(
        AeroSettings(
            enabled = preferences.getBoolean("aeroEnabled", false),
            glassStrength = preferences.getInt("aeroGlassStrength", AeroSettings().glassStrength).coerceIn(0, 100),
            customAccent = if (preferences.contains("aeroCustomAccent")) preferences.getInt("aeroCustomAccent", AERO_FALLBACK_ACCENT) else null,
        ),
    )
        private set
    internal var fontSizes by mutableStateOf(
        FontSizes(
            notes = preferences.getInt("noteFontScale", 100).coerceIn(75, 150),
            appLabels = preferences.getInt("appLabelFontScale", 100).coerceIn(75, 150),
        ),
    )
        private set
    internal var importingImage by mutableStateOf(false)
        private set
    internal var screenHeaders by mutableStateOf(
        ScreenHeaders.restore(preferences.getString("screenHeaders", null), preferences.getBoolean("showScreenHeaders", true)),
    )
        private set
    var tileLabelPosition by mutableStateOf(
        TileLabelPosition.entries.find { it.name == preferences.getString("tileLabelPosition", null) }
            ?: TileLabelPosition.BOTTOM_LEFT,
    )
        private set
    var drawerSettings by mutableStateOf(
        DrawerSettings(
            grid = preferences.getBoolean("drawerGrid", false),
            autoKeyboard = preferences.getBoolean("drawerKeyboard", false),
            listIcons = preferences.getBoolean("drawerListIcons", false),
            searchHiddenApps = preferences.getBoolean("drawerSearchHidden", false),
        ),
    )
        private set
    internal var motionSettings by mutableStateOf(
        MotionSettings(
            bendTiles = preferences.getBoolean("bendTiles", true),
            launch = TileLaunch.available.find { it.name == preferences.getString("tileLaunch", null) }
                ?: TileLaunch.TILE_FEEDBACK,
            returnToTile = preferences.getBoolean("returnToTile", true),
            durations = MotionAnimation.entries.mapNotNull { animation ->
                val duration = preferences.getInt(animation.preferenceKey, animation.defaultMillis)
                    .coerceIn(animationDurationRange)
                if (duration == animation.defaultMillis) null else animation to duration
            }.toMap(),
        ),
    )
        private set
    var colors by mutableStateOf(
        HomeColors(
            preferences.getInt("tileColor", DEFAULT_TILE_COLOR),
            preferences.getInt("textColor", DEFAULT_TEXT_COLOR),
            TileGradient(
                preferences.getBoolean("tileGradient", false),
                preferences.getInt("tileGradientStart", GRADIENT_START),
                preferences.getInt("tileGradientEnd", GRADIENT_END),
            ),
        ),
    )
        private set

    fun insertPage(index: Int) {
        val page = HomePage(UUID.randomUUID().toString(), pages.maxOf(HomePage::number) + 1)
        save(pages.toMutableList().apply { add(index, page) })
    }

    fun removePage(id: String): HomePage? {
        if (id == START_PAGE_ID) return null
        val page = pages.find { it.id == id } ?: return null
        save(pages - page)
        page.tiles.forEach(::forgetNote)
        return page
    }

    fun putTile(
        pageId: String, tile: Tile, replace: Boolean = false, alias: String? = null, initialNoteRevision: String? = null,
    ): Boolean {
        val page = pages.find { it.id == pageId } ?: return false
        val updated = page.withTile(tile, replace) ?: return false
        val shortcut = tile.content as? TileContent.Shortcut
        val names = if (alias != null && shortcut != null) aliases.withAlias(shortcut.component, alias) else aliases
        val note = tile.content as? TileContent.StickyNote
        val oldNote = page.tiles.find { it.cell == tile.cell }?.content as? TileContent.StickyNote
        val changedLink = note?.id?.takeIf { initialNoteRevision != null || note.file != oldNote?.file }
        save(pages.map { if (it.id == pageId) updated else it }, names, changedLink, initialNoteRevision)
        if (changedLink != null) noteFiles.linkChanged(changedLink)
        return true
    }

    fun putTiles(pageId: String, first: Tile, rest: List<TileContent>): Boolean {
        val page = pages.find { it.id == pageId } ?: return false
        val updated = page.addingTiles(first, rest) ?: return false
        update(updated)
        return true
    }

    internal fun moveTile(drop: TileDrop) {
        val source = pages.find { it.id == drop.sourceId } ?: return
        val destination = pages.find { it.id == drop.pageId } ?: return
        if (source.id == destination.id && drop.tile.cell == drop.cell) return
        val (updatedSource, updatedDestination) = drop.place(source, destination) ?: return
        // Save both positions together, keeping the note and widget identities on their tiles.
        save(pages.map { page ->
            when (page.id) {
                source.id -> updatedSource
                destination.id -> updatedDestination
                else -> page
            }
        })
    }

    fun removeRow(pageId: String, row: Int, total: Int): List<Tile> {
        val page = pages.find { it.id == pageId } ?: return emptyList()
        val (updated, removed) = page.removingRow(row, total) ?: return emptyList()
        update(updated)
        removed.forEach(::forgetNote)
        return removed
    }

    fun removeTile(pageId: String, tile: Tile) {
        val page = pages.find { it.id == pageId } ?: return
        if (tile !in page.tiles) return
        update(page.copy(tiles = page.tiles - tile))
        forgetNote(tile)
    }

    fun update(page: HomePage) {
        save(pages.map { if (it.id == page.id) page else it })
    }

    fun setAlias(component: ComponentName, name: String) {
        val updated = aliases.withAlias(component, name)
        if (updated == aliases) return
        preferences.edit { putString("aliases", JSONObject(updated).toString()) }
        aliases = updated
    }

    fun updateColors(updated: HomeColors) {
        preferences.edit { writeColors(updated) }
        colors = updated
    }

    internal fun updateAero(updated: AeroSettings) {
        preferences.edit {
            putBoolean("aeroEnabled", updated.enabled)
            putInt("aeroGlassStrength", updated.glassStrength)
            val custom = updated.customAccent
            if (custom == null) remove("aeroCustomAccent") else putInt("aeroCustomAccent", custom)
        }
        aero = updated
    }

    internal fun applyTheme(preset: HomeThemePreset) {
        val solid = preset.backgroundColor
        val updated = if (solid == null) background else background.copy(color = solid, useImage = false)
        val wallpaperId = if (preset.usesAero) localWallpaperId else solid?.let { images.systemWallpaperId() }
        preferences.edit {
            writeColors(preset.colors)
            putInt("tileCornerRadius", preset.cornerRadius)
            putString("tileLabelPosition", preset.labelPosition.name)
            putString("screenHeaders", preset.headers.name)
            if (preset.usesAero) putBoolean("aeroEnabled", true)
            writeBackground(updated, wallpaperId)
        }
        colors = preset.colors
        if (preset.usesAero) aero = aero.copy(enabled = true)
        tileCornerRadius = preset.cornerRadius
        tileLabelPosition = preset.labelPosition
        screenHeaders = preset.headers
        background = updated
        localWallpaperId = wallpaperId
    }

    internal fun updateFontSizes(updated: FontSizes) {
        preferences.edit {
            putInt("noteFontScale", updated.notes)
            putInt("appLabelFontScale", updated.appLabels)
        }
        fontSizes = updated
    }

    internal fun setBackgroundColor(color: Int) = updateBackground(background.copy(color = color, useImage = false))

    internal fun useSavedBackgroundImage() = updateBackground(background.copy(useImage = true))

    internal fun refreshSystemWallpaper() {
        if (localWallpaperId?.let { it != images.systemWallpaperId() } == true) useSystemWallpaper()
    }

    internal fun useSystemWallpaper() {
        preferences.edit { remove("localWallpaperId") }
        localWallpaperId = null
    }

    internal fun useLocalBackground() {
        val id = images.systemWallpaperId()
        preferences.edit { putInt("localWallpaperId", id) }
        localWallpaperId = id
    }

    internal fun setAppIcon(component: ComponentName, icon: PackedIcon?) {
        val key = component.flattenToString()
        val legacy = customIcons[key]
        val updated = if (icon == null) packedIcons - key else packedIcons + (key to icon.encode())
        preferences.edit {
            putString("packedIcons", JSONObject(updated).toString())
            if (legacy != null) putString("customIcons", JSONObject(customIcons - key).toString())
        }
        packedIcons = updated
        if (legacy != null) {
            customIcons = customIcons - key
            images.remove(legacy)
        }
    }

    internal fun setIconPack(packageName: String?) {
        preferences.edit { putString("iconPack", packageName) }
        iconPackPackage = packageName
    }

    internal fun setIconPackScope(scope: IconPackScope) {
        preferences.edit { putString("iconPackScope", scope.name) }
        iconPackScope = scope
    }

    internal fun setTileCornerRadius(radius: Int) {
        val updated = radius.coerceIn(0, 32)
        preferences.edit { putInt("tileCornerRadius", updated) }
        tileCornerRadius = updated
    }

    internal fun setCompactHomeMargins(enabled: Boolean) {
        preferences.edit { putBoolean("compactHomeMargins", enabled) }
        compactHomeMargins = enabled
    }

    internal fun setAppHidden(key: String, label: String?) {
        val updated = if (label == null) hiddenApps - key else hiddenApps + (key to label)
        preferences.edit { putString("hiddenApps", JSONObject(updated).toString()) }
        hiddenApps = updated
    }

    internal fun setGesture(gesture: HomeGesture, binding: GestureBinding) {
        val key = "gesture.${gesture.name}"
        preferences.edit {
            putString(key, binding.action.name)
            putString("$key.app", binding.component?.flattenToString())
        }
        gestures = gestures + (gesture to binding)
    }

    internal suspend fun importBackground(uri: Uri): Boolean {
        if (importingImage) return false
        importingImage = true
        return try {
            withContext(Dispatchers.IO) {
                val id = images.import(uri, 2560) ?: return@withContext false
                var retained = false
                try {
                    withContext(Dispatchers.Main) {
                        updateBackground(background.copy(image = id, useImage = true))
                        retained = true
                    }
                    true
                } finally {
                    if (!retained) images.remove(id)
                }
            }
        } finally {
            importingImage = false
        }
    }

    private fun updateBackground(updated: HomeBackground) {
        val oldImage = background.image
        val wallpaperId = images.systemWallpaperId()
        preferences.edit { writeBackground(updated, wallpaperId) }
        background = updated
        localWallpaperId = wallpaperId
        if (oldImage != updated.image) images.remove(oldImage)
    }

    internal fun updateScreenHeaders(mode: ScreenHeaders) {
        preferences.edit { putString("screenHeaders", mode.name) }
        screenHeaders = mode
    }

    fun updateTileLabelPosition(position: TileLabelPosition) {
        preferences.edit { putString("tileLabelPosition", position.name) }
        tileLabelPosition = position
    }

    fun updateDrawerSettings(updated: DrawerSettings) {
        preferences.edit {
            putBoolean("drawerGrid", updated.grid)
            putBoolean("drawerKeyboard", updated.autoKeyboard)
            putBoolean("drawerListIcons", updated.listIcons)
            putBoolean("drawerSearchHidden", updated.searchHiddenApps)
        }
        drawerSettings = updated
    }

    internal fun updateMotionSettings(updated: MotionSettings) {
        preferences.edit {
            putBoolean("bendTiles", updated.bendTiles)
            putString("tileLaunch", updated.launch.name)
            putBoolean("returnToTile", updated.returnToTile)
            for (animation in MotionAnimation.entries) {
                val duration = updated.durations[animation]
                if (duration == null) remove(animation.preferenceKey) else putInt(animation.preferenceKey, duration)
            }
        }
        motionSettings = updated
    }

    fun noteText(id: String) = noteState(id).value

    fun writeNote(id: String, text: String) {
        val state = noteState(id)
        if (state.value == text) return
        state.value = text
        preferences.edit { putString("note.$id", text) }
    }

    internal fun noteRevision(id: String) = preferences.getString("noteRevision.$id", null)

    internal fun recordNoteSync(id: String, revision: String, text: String = noteText(id)) {
        noteState(id).value = text
        preferences.edit {
            putString("note.$id", text)
            putString("noteRevision.$id", revision)
        }
    }

    internal fun linkedNotes() = pages.asSequence().flatMap { it.tiles.asSequence() }
        .mapNotNull { it.content as? TileContent.StickyNote }.filter { it.file != null }

    private fun noteState(id: String) = noteStates.getOrPut(id) {
        mutableStateOf(preferences.getString("note.$id", "").orEmpty())
    }

    private fun forgetNote(tile: Tile) {
        val note = tile.content as? TileContent.StickyNote ?: return
        preferences.edit {
            remove("note.${note.id}")
            remove("noteRevision.${note.id}")
        }
        noteStates.remove(note.id)
        noteFiles.linkChanged(note.id)
    }

    private fun save(
        updated: List<HomePage>, names: Map<String, String> = aliases,
        changedNoteLink: String? = null, initialNoteRevision: String? = null,
    ) {
        preferences.edit {
            putString("pages", pagesToJson(updated).toString())
            if (names != aliases) putString("aliases", JSONObject(names).toString())
            if (changedNoteLink != null) putString("noteRevision.$changedNoteLink", initialNoteRevision)
        }
        pages = updated
        aliases = names
    }

    private fun load(): List<HomePage>? {
        val value = preferences.getString("pages", null) ?: return null
        return try {
            pagesFromJson(JSONArray(value)).takeIf { it.isNotEmpty() }
        } catch (_: JSONException) {
            null
        }
    }

    private fun loadStringMap(key: String): Map<String, String> = try {
        val data = JSONObject(preferences.getString(key, "{}") ?: "{}")
        data.keys().asSequence().associateWith(data::getString)
    } catch (_: JSONException) {
        emptyMap()
    }
}

data class HomeColors(val tile: Int, val text: Int, val gradient: TileGradient = TileGradient())

internal data class HomeBackground(val color: Int, val image: String? = null, val useImage: Boolean = true) {
    val visibleImage get() = image.takeIf { useImage }
}
internal data class FontSizes(val notes: Int = 100, val appLabels: Int = 100)

data class DrawerSettings(
    val grid: Boolean,
    val autoKeyboard: Boolean,
    val listIcons: Boolean,
    val searchHiddenApps: Boolean,
)

private fun Map<String, String>.withAlias(component: ComponentName, name: String): Map<String, String> {
    val key = component.flattenToString()
    val alias = name.trim()
    return if (alias.isEmpty()) this - key else this + (key to alias)
}

private fun SharedPreferences.Editor.writeColors(colors: HomeColors) {
    putInt("tileColor", colors.tile)
    putInt("textColor", colors.text)
    putBoolean("tileGradient", colors.gradient.enabled)
    putInt("tileGradientStart", colors.gradient.start)
    putInt("tileGradientEnd", colors.gradient.end)
}

private fun SharedPreferences.Editor.writeBackground(background: HomeBackground, wallpaperId: Int?) {
    putInt("backgroundColor", background.color)
    putString("backgroundImage", background.image)
    putBoolean("backgroundUsesImage", background.useImage)
    if (wallpaperId == null) remove("localWallpaperId") else putInt("localWallpaperId", wallpaperId)
}

internal fun pagesToJson(pages: List<HomePage>): JSONArray = JSONArray(pages.map { page ->
    JSONObject()
        .put("id", page.id)
        .put("number", page.number)
        .put("columns", page.columns)
        .put("tiles", JSONArray(page.tiles.map(Tile::toJson)))
        .put("name", page.name)
        .put("rows", page.rowCount)
})

internal fun pagesFromJson(array: JSONArray): List<HomePage> = List(array.length()) { index ->
    val page = array.getJSONObject(index)
    val tiles = page.getJSONArray("tiles")
    HomePage(
        id = page.getString("id"),
        number = page.getInt("number"),
        columns = page.getInt("columns"),
        tiles = List(tiles.length()) { tileFromJson(tiles.getJSONObject(it)) },
        name = page.optString("name").takeIf { it.isNotBlank() },
        rowCount = page.optInt("rows").takeIf { it > 0 },
    )
}

internal fun Tile.toJson(): JSONObject = JSONObject()
    .put("row", cell.row)
    .put("column", cell.column)
    .put("width", columns)
    .put("height", rows)
    .put("backgroundColor", backgroundColor)
    .put("textColor", textColor)
    .put("aeroAccent", aeroAccent.takeIf { it })
    .put("widgetOffsetX", widgetOffset.x.takeUnless { it == 0 })
    .put("widgetOffsetY", widgetOffset.y.takeUnless { it == 0 })
    .apply {
        when (val item = content) {
            is TileContent.Shortcut -> {
                put("label", item.label)
                put("component", item.component.flattenToString())
                put("showLabel", item.showLabel)
                put("showIcon", item.showIcon)
            }
            is TileContent.Widget -> {
                put("label", item.label)
                put("widgetId", item.widgetId)
                put("zeroPadding", item.zeroPadding)
                put("launchAppOnTap", item.launchAppOnTap)
                put("provider", item.provider?.flattenToString())
            }
            is TileContent.Folder -> put("folder", JSONObject()
                .put("name", item.name)
                .put("packedIcon", item.packedIcon)
                .put("preview", item.preview.takeUnless { it == FolderPreview.ICON_OR_LABEL }?.name)
                .put("apps", JSONArray(item.apps.map {
                    JSONObject().put("component", it.component.flattenToString()).put("label", it.label)
                })))
            is TileContent.StickyNote -> {
                put("noteId", item.id)
                item.file?.let { put("noteFile", it.toJson()) }
            }
            TileContent.ClockDate -> put("clock", true)
            TileContent.AllApps -> put("allApps", true)
        }
    }

internal fun tileFromJson(value: JSONObject): Tile {
    val content = when {
        value.has("noteId") -> TileContent.StickyNote(
            value.getString("noteId"), value.optJSONObject("noteFile")?.let(::noteFileFromJson),
        )
        value.has("clock") -> TileContent.ClockDate
        value.optBoolean("allApps") -> TileContent.AllApps
        value.has("folder") -> {
            val folder = value.getJSONObject("folder")
            val apps = folder.getJSONArray("apps")
            TileContent.Folder(
                name = folder.getString("name"),
                apps = List(apps.length()) { index ->
                    val app = apps.getJSONObject(index)
                    FolderApp(
                        ComponentName.unflattenFromString(app.getString("component"))
                            ?: throw JSONException("Invalid folder app component"),
                        app.getString("label"),
                    )
                },
                packedIcon = folder.optString("packedIcon").takeIf { PackedIcon.decode(it) != null },
                preview = FolderPreview.entries.firstOrNull { it.name == folder.optString("preview") }
                    ?: FolderPreview.ICON_OR_LABEL,
            )
        }
        value.has("widgetId") -> TileContent.Widget(
            value.getInt("widgetId"), value.getString("label"), value.getBoolean("zeroPadding"),
            value.optBoolean("launchAppOnTap"),
            value.optString("provider").let(ComponentName::unflattenFromString),
        )
        else -> {
            val component = ComponentName.unflattenFromString(value.getString("component"))
                ?: throw JSONException("Invalid shortcut component")
            val showLabel = value.getBoolean("showLabel")
            TileContent.Shortcut(
                component, value.getString("label"), showLabel,
                showIcon = !showLabel || value.optBoolean("showIcon", true),
            )
        }
    }
    return Tile(
        Cell(value.getInt("column"), value.getInt("row")),
        content,
        value.getInt("width"),
        value.getInt("height"),
        backgroundColor = value.optInt("backgroundColor").takeIf { value.has("backgroundColor") },
        textColor = value.optInt("textColor").takeIf { value.has("textColor") },
        aeroAccent = value.optBoolean("aeroAccent"),
        widgetOffset = IntOffset(
            value.optInt("widgetOffsetX").coerceIn(widgetOffsetRange),
            value.optInt("widgetOffsetY").coerceIn(widgetOffsetRange),
        ),
    )
}
