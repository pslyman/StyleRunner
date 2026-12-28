package io.github.pslyman.stylerunner

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePageTest {
    @Test
    fun aeroAccentsStayCustomAndPrioritizeReadableTiles() {
        val wallpaper = 0xFF4872AA.toInt()
        val automatic = AeroSettings().palette(wallpaper)
        val custom = AeroSettings(customAccent = 0xFFC56262.toInt())
        val base = Color(AERO_BASE_COLOR)
        val standard = automatic.tileColor(base, featured = false, hasReadingContent = false)
        val featured = automatic.tileColor(base, featured = true, hasReadingContent = false)
        val note = automatic.tileColor(base, featured = false, hasReadingContent = true)

        assertTrue(standard.alpha < featured.alpha)
        assertTrue(standard.alpha < note.alpha)
        assertEquals(
            custom.palette(wallpaper).tileColor(base, featured = true, hasReadingContent = false),
            custom.palette(0xFF27AD56.toInt()).tileColor(base, featured = true, hasReadingContent = false),
        )
    }

    @Test
    fun explicitlyTransparentTilesKeepTheirOverrideInAero() {
        val tile = Tile(Cell(0, 0), TileContent.AllApps, backgroundColor = 0, aeroAccent = true)
        val page = HomePage(START_PAGE_ID, 1, tiles = listOf(tile))
        val rows = GridRows(800, 100, 4, fitViewport = false, layoutRows = 1)
        val colors = HomeColors(AERO_BASE_COLOR, DEFAULT_TEXT_COLOR, TileGradient(enabled = true))
        val surface = colors.surfaceFor(
            tile, page, 100.dp, 4.dp, LayoutDirection.Ltr, rows, Density(1f), AeroSettings().palette(AERO_FALLBACK_ACCENT),
        )

        assertEquals(Color.Transparent, surface.color)
    }

    @Test
    fun aeroGlazesTheSharedGradientAndPreservesIndividualTileColors() {
        val first = Tile(Cell(0, 0), TileContent.AllApps)
        val last = first.copy(cell = Cell(1, 0))
        val page = HomePage(START_PAGE_ID, 1, columns = 2, tiles = listOf(first, last))
        val rows = GridRows(800, 100, 4, fitViewport = false, layoutRows = 1)
        val gradient = TileGradient(enabled = true)
        val colors = HomeColors(AERO_BASE_COLOR, DEFAULT_TEXT_COLOR, gradient)
        val palette = AeroSettings(glassStrength = 100).palette(AERO_FALLBACK_ACCENT)

        fun fill(tile: Tile) =
            colors.surfaceFor(tile, page, 100.dp, 4.dp, LayoutDirection.Ltr, rows, Density(1f), palette).color

        assertEquals(
            palette.tileColor(Color(gradient.start), featured = false, hasReadingContent = false).toArgb(),
            fill(first).toArgb(),
        )
        assertEquals(
            palette.tileColor(Color(gradient.end), featured = false, hasReadingContent = false).toArgb(),
            fill(last).toArgb(),
        )
        val custom = 0xFFB04E32.toInt()
        val customFill = fill(last.copy(backgroundColor = custom))
        assertEquals(custom, customFill.copy(alpha = 1f).toArgb())
        assertTrue(customFill.alpha < 1f)
    }

    @Test
    fun aeroDefaultLabelsStayReadableAtMaximumGlassOnWhite() {
        val palette = AeroSettings(glassStrength = 100).palette(0xFFFFFFFF.toInt())
        for (featured in listOf(false, true)) {
            val fill = palette.tileColor(Color(AERO_BASE_COLOR), featured, hasReadingContent = false)
            val backing = fill.compositeOver(Color.White).luminance()
            val contrast = (Color(DEFAULT_TEXT_COLOR).luminance() + 0.05f) / (backing + 0.05f)
            assertTrue("Contrast for featured=$featured: $contrast", contrast >= 4.5f)
        }
    }

    @Test
    fun hiddenHeadersFitWholeRowsWithoutChangingTheSizeOfSparsePages() {
        val grid = GridRows(viewportHeight = 881, nominalPitch = 191, gap = 4, fitViewport = true, layoutRows = 1)

        assertEquals(5, grid.rowsThatFit)
        assertEquals(881, grid.height(0, 5))
        assertTrue(grid.height(0, 1) < 191)
        assertEquals(grid.height(0, 1) + 4 + grid.height(1, 1), grid.height(0, 2))
        assertEquals(2, grid.rowAt(grid.top(3) - 0.5f))
        assertEquals(3, grid.rowAt(grid.top(3).toFloat()))
    }

    @Test
    fun anAlmostFullPageCanAbsorbTheSpaceFromTheHiddenHeader() {
        val grid = GridRows(viewportHeight = 881, nominalPitch = 191, gap = 4, fitViewport = true, layoutRows = 4)

        assertEquals(4, grid.rowsThatFit)
        assertEquals(881, grid.height(0, 4))
    }

    @Test
    fun aDenseEightRowPageFitsEvenIfTenSquareRowsWouldNearlyFit() {
        val grid = GridRows(viewportHeight = 2380, nominalPitch = 250, gap = 10, fitViewport = true, layoutRows = 8)

        assertEquals(8, grid.rowsThatFit)
        assertEquals(2380, grid.height(0, 8))
    }

    @Test
    fun visibleHeadersKeepSquareCellDimensions() {
        val grid = GridRows(viewportHeight = 811, nominalPitch = 191, gap = 4, fitViewport = false, layoutRows = 4)

        assertEquals(4, grid.rowsThatFit)
        assertEquals(187, grid.height(0, 1))
        assertEquals(191, grid.top(1))
    }

    @Test
    fun oldHeaderSettingsRestoreUntilAnExplicitModeIsSaved() {
        assertEquals(ScreenHeaders.PER_PAGE, ScreenHeaders.restore(null, previouslyVisible = true))
        assertEquals(ScreenHeaders.HIDDEN, ScreenHeaders.restore(null, previouslyVisible = false))
        assertEquals(ScreenHeaders.NAVIGATION_ROW, ScreenHeaders.restore("NAVIGATION_ROW", previouslyVisible = false))
    }

    @Test
    fun aSolidBackgroundCanHideAnImportedImageWithoutDiscardingIt() {
        val saved = HomeBackground(0xFF101117.toInt(), image = "saved-artwork")
        val solid = saved.copy(color = 0xFF000000.toInt(), useImage = false)

        assertNull(solid.visibleImage)
        assertEquals(saved.visibleImage, solid.copy(useImage = true).visibleImage)
    }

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
    fun swapsPreserveDifferentFootprintsAndTileIdentityBetweenScreens() {
        val note = Tile(Cell(0, 0), TileContent.StickyNote("keep"), columns = 2, backgroundColor = 0)
        val widget = widget(23, column = 1, row = 1, columns = 1, rows = 2)
        val start = HomePage(START_PAGE_ID, 1, tiles = listOf(note), rowCount = 3)
        val other = HomePage("other", 2, tiles = listOf(widget), rowCount = 3)
        val drop = TileDrop(start.id, note, other.id, widget.cell, swap = widget)

        val (updatedStart, updatedOther) = requireNotNull(drop.place(start, other))

        assertEquals(listOf(widget.copy(cell = note.cell)), updatedStart.tiles)
        assertEquals(listOf(note.copy(cell = widget.cell)), updatedOther.tiles)
        assertNull(drop.place(start.copy(rowCount = 1), other))
        assertNull(drop.place(start, other.copy(columns = 2)))
        assertNull(drop.place(start, other.copy(tiles = emptyList())))
    }

    @Test
    fun sameScreenSwapChecksItsNewFootprintsAgainstEachOtherAndAgainstNeighbors() {
        val wide = widget(1, column = 0, row = 1, columns = 2, rows = 1)
        val tall = widget(2, column = 1, row = 0, columns = 1, rows = 3)
        val page = HomePage(START_PAGE_ID, 1, tiles = listOf(wide, tall), rowCount = 4)
        val adjoiningWide = wide.copy(cell = Cell(0, 0))
        val adjoiningTall = tall.copy(cell = Cell(0, 1))
        val adjoiningPage = page.copy(tiles = listOf(adjoiningWide, adjoiningTall))
        val overlapping = TileDrop(page.id, adjoiningWide, page.id, adjoiningTall.cell, swap = adjoiningTall)
        assertNull(overlapping.place(adjoiningPage, adjoiningPage))

        val separatedTall = tall.copy(cell = Cell(2, 0))
        val separatedPage = page.copy(tiles = listOf(wide, separatedTall))
        val fitting = TileDrop(page.id, wide, page.id, separatedTall.cell, swap = separatedTall)
        val (updated, destination) = requireNotNull(fitting.place(separatedPage, separatedPage))
        assertEquals(setOf(wide.copy(cell = separatedTall.cell), separatedTall.copy(cell = wide.cell)), updated.tiles.toSet())
        assertEquals(updated, destination)

        val occupied = separatedPage.copy(tiles = separatedPage.tiles + Tile(Cell(0, 2), TileContent.AllApps))
        assertNull(fitting.place(occupied, occupied))
    }

    @Test
    fun aShortTileAtTheTopOrBottomShiftsATallWidgetByOnlyOneRow() {
        val large = widget(23, column = 0, row = 0, columns = 4, rows = 4)
        val strip = Tile(Cell(0, 4), TileContent.StickyNote("keep"), columns = 4, backgroundColor = 0)
        val page = HomePage(START_PAGE_ID, 1, tiles = listOf(large, strip), rowCount = 5)
        val top = TileDrop(page.id, strip, page.id, Cell(0, 0), swap = large).placements().single()
        val (updated, _) = requireNotNull(top.place(page, page))
        assertEquals(setOf(strip.copy(cell = Cell(0, 0)), large.copy(cell = Cell(0, 1))), updated.tiles.toSet())

        val movedLarge = updated.tiles.single { it.content == large.content }
        val movedStrip = updated.tiles.single { it.content == strip.content }
        val bottom = TileDrop(page.id, movedStrip, page.id, Cell(0, 4), swap = movedLarge).placements().single()
        assertEquals(page.tiles.toSet(), bottom.place(updated, updated)?.first?.tiles?.toSet())
    }

    @Test
    fun atACornerTheLargerTileFavorsSlidingIntoTheFreedSpace() {
        val large = widget(23, column = 1, row = 1, columns = 3, rows = 3)
        val small = Tile(Cell(4, 1), TileContent.AllApps)
        val page = HomePage(START_PAGE_ID, 1, columns = 5, tiles = listOf(large, small), rowCount = 5)
        val options = TileDrop(page.id, small, page.id, Cell(1, 1), swap = large).placements()
        val drop = options.first()
        assertEquals(Cell(2, 1), drop.swapCell)
        val (updated, _) = requireNotNull(drop.place(page, page))
        assertEquals(setOf(small.copy(cell = Cell(1, 1)), large.copy(cell = Cell(2, 1))), updated.tiles.toSet())
    }

    @Test
    fun slideCannotPushAnUnrelatedTileOrSubstituteADifferentDropEdge() {
        val large = widget(23, column = 0, row = 1, columns = 4, rows = 4)
        val obstacle = Tile(Cell(0, 5), TileContent.AllApps)
        val small = Tile(Cell(0, 6), TileContent.StickyNote("keep"), columns = 4)
        val page = HomePage(START_PAGE_ID, 1, tiles = listOf(large, obstacle, small), rowCount = 7)
        val aimedAtTop = TileDrop(page.id, small, page.id, Cell(0, 1), swap = large).placements().single()
        val aimedAtBottom = TileDrop(page.id, small, page.id, Cell(0, 4), swap = large).placements().single()
        assertNull(aimedAtTop.place(page, page))
        assertNotNull(aimedAtBottom.place(page, page))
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
