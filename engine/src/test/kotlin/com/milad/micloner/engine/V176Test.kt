package com.milad.micloner.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.7.6: folder colour palette and page-scoped selection. */
class V176Test {

    @Test
    fun paletteHasTwoEvenRowsWithAutoFirstAndCustomLast() {
        val rows = FolderPalette.rows()
        assertEquals(2, rows.size)
        assertEquals(rows[0].size, rows[1].size)
        assertEquals(FolderPalette.Slot.Auto, rows[0].first())
        assertEquals(FolderPalette.Slot.Custom, rows[1].last())
        val swatches = rows.flatten().filterIsInstance<FolderPalette.Slot.Swatch>()
        assertTrue(swatches.size in 20..24)
        assertEquals(swatches.size, swatches.map { it.argb }.toSet().size) // no duplicates
    }

    @Test
    fun paletteWithoutAutoStillEndsWithCustom() {
        val rows = FolderPalette.rows(withAuto = false)
        assertFalse(rows.flatten().contains(FolderPalette.Slot.Auto))
        assertEquals(FolderPalette.Slot.Custom, rows.flatten().last())
    }

    @Test
    fun everyOlderPickerColourIsStillASwatch() {
        FolderPalette.LEGACY.forEach { assertTrue(it in FolderPalette.SWATCHES); assertFalse(FolderPalette.isCustom(it)) }
        assertFalse(FolderPalette.isCustom(null))
        assertTrue(FolderPalette.isCustom(0xFF123456.toInt()))
    }

    @Test
    fun tickInkFollowsTheSwatch() {
        assertTrue(FolderPalette.inkIsDark(0xFFCDDC39.toInt()))  // lime → dark tick
        assertTrue(FolderPalette.inkIsDark(0xFFFFC107.toInt()))  // amber → dark tick
        assertFalse(FolderPalette.inkIsDark(0xFF3F51B5.toInt())) // indigo → white tick
        assertFalse(FolderPalette.inkIsDark(0xFF795548.toInt())) // brown → white tick
    }

    @Test
    fun folderSelectionNeverTouchesTheClonesTabSelection() {
        val tab = setOf("a.1")
        var folder = emptySet<String>()
        folder = ScopedSelection.toggle(folder, listOf("f.1"))
        folder = ScopedSelection.toggle(folder, listOf("f.2"))
        assertEquals(setOf("f.1", "f.2"), folder)
        assertEquals(setOf("a.1"), tab)
        folder = ScopedSelection.toggle(folder, listOf("f.1"))
        assertEquals(setOf("f.2"), folder)
    }

    @Test
    fun selectAllIsScopedToThePage() {
        val inFolder = listOf("f.1", "f.2", "f.3")
        val s = ScopedSelection.toggleAll(setOf("f.1"), inFolder)
        assertEquals(inFolder.toSet(), s)
        assertTrue(ScopedSelection.allSelected(s, inFolder))
        assertEquals(emptySet<String>(), ScopedSelection.toggleAll(s, inFolder))
        assertFalse(ScopedSelection.allSelected(emptySet(), emptyList()))
    }

    @Test
    fun folderTileTogglesAllItsClones() {
        val s = ScopedSelection.toggle(setOf("x.1"), listOf("x.1", "x.2"))
        assertEquals(setOf("x.1", "x.2"), s)
        assertEquals(emptySet<String>(), ScopedSelection.toggle(s, listOf("x.1", "x.2")))
    }

    @Test
    fun pruneDropsClonesThatLeftThePage() {
        assertEquals(setOf("f.2"), ScopedSelection.prune(setOf("f.1", "f.2"), listOf("f.2", "f.3")))
        val same = setOf("f.2")
        assertTrue(ScopedSelection.prune(same, listOf("f.2")) === same)
    }
}
