package io.github.pslyman.stylerunner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePageTest {
    @Test
    fun reducingColumnsKeepsFittingTilesAndRepositionsOverflowWithoutResizing() {
        val fixed = widget(1, column = 0, row = 0, columns = 2, rows = 2)
        val overflow = widget(2, column = 2, row = 0, columns = 2, rows = 2)
        val page = HomePage("start", 1, columns = 4, tiles = listOf(fixed, overflow))

        val updated = page.withColumns(2)
        assertNotNull(updated)
        assertEquals(listOf(fixed, overflow.copy(cell = Cell(0, 2))), updated!!.tiles)
    }

    @Test
    fun reducingColumnsRejectsALayoutThatWouldNarrowAnyTile() {
        val wide = widget(1, column = 0, row = 0, columns = 3, rows = 1)
        val page = HomePage("start", 1, columns = 4, tiles = listOf(wide))

        assertNull(page.withColumns(2))
        assertEquals(listOf(wide), page.withColumns(3)?.tiles)
    }

    @Test
    fun resizingHeightRespectsTilesInOtherRowsAndColumns() {
        val edited = widget(1, column = 0, row = 0, columns = 2, rows = 2)
        val below = widget(2, column = 1, row = 2, columns = 1, rows = 1)
        val beside = widget(3, column = 2, row = 0, columns = 1, rows = 2)
        val page = HomePage("start", 1, columns = 4, tiles = listOf(edited, below, beside))

        assertTrue(page.canPlace(edited.copy(rows = 1)))
        assertFalse(page.canPlace(edited.copy(rows = 3)))
        assertEquals(2, page.maxWidthAt(Cell(2, 2)))
    }

    @Test
    fun rectangularSelectionNormalizesEitherDragDirectionWithoutSelectingFullRows() {
        val topLeft = Cell(0, 1)
        val bottomRight = Cell(1, 2)
        val region = GridRegion.between(bottomRight, topLeft)

        assertEquals(GridRegion(topLeft, columns = 2, rows = 2), region)
        assertEquals(region, GridRegion.between(topLeft, bottomRight))
        assertTrue(region.covers(1, 2))
        assertFalse(region.covers(2, 2))
        assertFalse(region.covers(0, 3))
    }

    @Test
    fun rectanglesCannotIncludeOccupiedCellsOrExtendPastTheGrid() {
        val occupied = widget(1, column = 2, row = 0, columns = 2, rows = 2)
        val page = HomePage(START_PAGE_ID, 1, columns = 5, tiles = listOf(occupied))

        assertTrue(page.canPlace(GridRegion(Cell(0, 0), columns = 2, rows = 2)))
        assertFalse(page.canPlace(GridRegion(Cell(0, 0), columns = 3, rows = 2)))
        assertFalse(page.canPlace(occupied.region))
        assertFalse(page.canPlace(GridRegion(Cell(4, 0), columns = 2, rows = 1)))
    }

    @Test
    fun editingAWidgetCanChangeBothDimensionsWithoutOverlappingItsNeighbors() {
        val placed = widget(1, column = 0, row = 0, columns = 2, rows = 2)
        val neighbor = widget(2, column = 2, row = 0, columns = 1, rows = 1)
        val page = HomePage(START_PAGE_ID, 1, columns = 4, tiles = listOf(placed, neighbor))
        val shortened = placed.copy(rows = 1)

        assertEquals(listOf(shortened, neighbor), page.withTile(shortened, replace = true)?.tiles)
        val narrowed = placed.copy(columns = 1)
        assertEquals(listOf(narrowed, neighbor), page.withTile(narrowed, replace = true)?.tiles)
        assertNull(page.withTile(placed.copy(columns = 3), replace = true))
        assertNull(page.withTile(shortened))
    }

    @Test
    fun appDrawerFolderCanShrinkToOneCellWithoutIgnoringOtherTiles() {
        val folder = Tile(Cell(0, 0), TileContent.AllApps, columns = 2, rows = 2)
        val neighbor = widget(1, column = 2, row = 0, columns = 1, rows = 1)
        val page = HomePage(START_PAGE_ID, 1, tiles = listOf(folder, neighbor))
        val compact = folder.copy(columns = 1, rows = 1)

        assertEquals(listOf(compact, neighbor), page.withTile(compact, replace = true)?.tiles)
        assertNull(page.withTile(folder.copy(columns = 3), replace = true))
    }

    @Test
    fun aFolderCanBeRenamedAndResizedInOneEdit() {
        val folder = Tile(Cell(0, 0), TileContent.Folder("Work", emptyList()))
        val page = HomePage(START_PAGE_ID, 1, tiles = listOf(folder), rowCount = 2)
        val updated = folder.copy(content = TileContent.Folder("Essentials", emptyList()), columns = 2, rows = 2)

        assertEquals(listOf(updated), page.withTile(updated, replace = true)?.tiles)
        assertNull(page.withTile(updated.copy(rows = 3), replace = true))
    }

    @Test
    fun existingNoteCanShrinkToOneCellAndStillRespectsNeighbors() {
        val note = Tile(Cell(0, 0), TileContent.StickyNote("saved-note"), columns = 2, rows = 2)
        val compact = note.copy(columns = 1, rows = 1)
        val page = HomePage(START_PAGE_ID, 1, tiles = listOf(note))
        val resized = requireNotNull(page.withTile(compact, replace = true))
        val neighbor = Tile(Cell(1, 0), TileContent.AllApps)
        val withNeighbor = requireNotNull(resized.withTile(neighbor))

        assertEquals(listOf(compact), resized.tiles)
        assertEquals(note.content, resized.tiles.single().content)
        assertNull(withNeighbor.withTile(note, replace = true))
    }

    @Test
    fun movingPreservesSpansAndRejectsOccupiedAndOutOfBoundsSlots() {
        val tile = widget(1, column = 0, row = 0, columns = 2, rows = 2)
        val obstacle = widget(2, column = 2, row = 0, columns = 1, rows = 1)
        val page = HomePage(START_PAGE_ID, 1, columns = 4, tiles = listOf(tile, obstacle), rowCount = 3)
        assertEquals(tile.copy(cell = Cell(1, 1)), page.movingTile(tile.cell, Cell(1, 1))?.tiles?.first())
        assertNull(page.movingTile(tile.cell, Cell(1, 0)))
        assertNull(page.movingTile(tile.cell, Cell(0, 2)))
    }

    @Test
    fun bulkPlacementHonorsTheFirstRegionAndFillsRemainingSlotsInRowOrder() {
        val existing = Tile(Cell(0, 0), TileContent.AllApps)
        val first = Tile(Cell(1, 0), TileContent.StickyNote("first"), rows = 2)
        val rest = listOf(TileContent.StickyNote("second"), TileContent.StickyNote("third"))
        val page = HomePage(START_PAGE_ID, 1, columns = 2, tiles = listOf(existing), rowCount = 2)
        assertNull(page.addingTiles(first, rest))
        val updated = page.copy(rowCount = null).addingTiles(first, rest)
        assertEquals(
            listOf(existing, first, Tile(Cell(0, 1), rest[0]), Tile(Cell(0, 2), rest[1])),
            updated?.tiles,
        )
    }

    @Test
    fun removingARowDeletesEveryIntersectingTileAndShiftsLowerTiles() {
        val spanning = widget(1, column = 0, row = 0, columns = 1, rows = 2)
        val lower = Tile(Cell(1, 2), TileContent.StickyNote("lower"))
        val page = HomePage(START_PAGE_ID, 1, columns = 2, tiles = listOf(spanning, lower), rowCount = 3)
        val (updated, removed) = requireNotNull(page.removingRow(1, total = 3))
        assertEquals(2, updated.rowCount)
        assertEquals(listOf(lower.copy(cell = Cell(1, 1))), updated.tiles)
        assertEquals(listOf(spanning), removed)
        assertNull(page.copy(rowCount = 1).removingRow(0, total = 1))
    }

    private fun widget(id: Int, column: Int, row: Int, columns: Int, rows: Int) =
        Tile(Cell(column, row), TileContent.Widget(id, "Widget $id", false), columns, rows)
}
