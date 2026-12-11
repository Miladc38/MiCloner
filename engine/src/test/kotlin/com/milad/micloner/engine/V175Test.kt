package com.milad.micloner.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.7.5: folder membership (one clone in a folder) and automatic folder colours. */
class V175Test {
    private val none: (String) -> Boolean = { false }

    @Test
    fun singleCloneMovedIntoItsAppFolderShowsAFolder() {
        val a = FolderRules.moveTo(emptyMap(), listOf("com.a.clone1"), FolderRules.autoId("com.a"))
        val id = FolderRules.folderOf("com.a.clone1", "com.a", a, none)
        assertEquals("src:com.a", id)
        assertTrue(FolderRules.shows(id!!, listOf("com.a.clone1"), a))
    }

    @Test
    fun singleCloneWithoutChoiceStaysAPlainTile() {
        val id = FolderRules.folderOf("com.a.clone1", "com.a", emptyMap(), none)!!
        assertEquals(2, FolderRules.minMembers(id, listOf("com.a.clone1"), emptyMap()))
        assertFalse(FolderRules.shows(id, listOf("com.a.clone1"), emptyMap()))
        assertTrue(FolderRules.shows(id, listOf("com.a.clone1", "com.a.clone2"), emptyMap()))
    }

    @Test
    fun singleCloneInOwnFolderAndInAnotherAppsFolder() {
        val own = FolderRules.moveTo(emptyMap(), listOf("com.b.x"), "u:1234")
        assertTrue(FolderRules.shows("u:1234", listOf("com.b.x"), own))
        val other = FolderRules.moveTo(emptyMap(), listOf("com.b.x"), "src:com.c")
        assertEquals("src:com.c", FolderRules.folderOf("com.b.x", "com.b", other, none))
        assertTrue(FolderRules.shows("src:com.c", listOf("com.b.x"), other))
    }

    @Test
    fun removingOneCloneLeavesNoFolder() {
        val a = FolderRules.moveTo(mapOf("com.a.1" to "u:9"), listOf("com.a.1"), null)
        assertNull(FolderRules.folderOf("com.a.1", "com.a", a, none))
        assertNull(FolderRules.folderOf("com.a.2", "com.a", emptyMap()) { it == "src:com.a" })
    }

    @Test
    fun moveManyAtOnce() {
        val a = FolderRules.moveTo(emptyMap(), listOf("p1", "p2", "p3"), "u:x")
        assertEquals(setOf("u:x"), a.values.toSet())
        assertEquals(3, a.size)
    }

    @Test
    fun hashedColourIsStableAndFromThePalette() {
        val c = FolderRules.hashed("src:org.telegram.messenger")
        assertEquals(c, FolderRules.hashed("src:org.telegram.messenger"))
        assertTrue(c in FolderRules.PALETTE)
        // different apps spread over the palette
        assertTrue((1..40).map { FolderRules.hashed("src:app$it") }.toSet().size >= 6)
    }

    @Test
    fun greyAndWhiteIconColoursAreRejected() {
        assertNull(FolderRules.normalize(0xFFFFFFFF.toInt()))
        assertNull(FolderRules.normalize(0xFF808080.toInt()))
        assertNull(FolderRules.normalize(0xFF9A9C9E.toInt()))
        assertNull(FolderRules.normalize(0xFF000000.toInt()))
        assertEquals(FolderRules.hashed("k"), FolderRules.pick(listOf(0xFFFFFFFF.toInt(), 0xFF777777.toInt()), "k"))
    }

    @Test
    fun vividColoursAreKeptReadable() {
        val red = FolderRules.normalize(0xFFB71C1C.toInt())
        assertNotNull(red)
        val pale = FolderRules.normalize(0xFFFFE0E6.toInt())!! // light pink → deeper pink
        for (col in listOf(red!!, pale)) {
            val r = (col shr 16 and 0xFF) / 255f; val g = (col shr 8 and 0xFF) / 255f; val b = (col and 0xFF) / 255f
            val l = (maxOf(r, g, b) + minOf(r, g, b)) / 2f
            assertTrue("lightness $l", l in 0.36f..0.60f)
        }
        // red stays red
        assertTrue((red shr 16 and 0xFF) > (red shr 8 and 0xFF) * 2)
    }
}
