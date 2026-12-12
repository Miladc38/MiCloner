package com.milad.micloner.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ListSortingTest {
    data class A(val pkg: String, val label: String, val t: Long, val size: Long)
    private val list = listOf(A("c", "تلگرام", 3, 10), A("a", "بله", 1, 30), A("b", "Chrome", 2, 20), A("d", "اسنپ", 4, 5))

    @Test
    fun sortsPinnedFirstThenByMode() {
        val fa = Locale("fa")
        val name = ListSorting.sort(list, ListSorting.Mode.NAME, emptySet(), { it.pkg }, { it.label }, locale = fa).map { it.label }
        // Persian alphabet: ا … ب … ت
        assertTrue(name.indexOf("اسنپ") < name.indexOf("بله") && name.indexOf("بله") < name.indexOf("تلگرام"))
        val upd = ListSorting.sort(list, ListSorting.Mode.UPDATED, setOf("a"), { it.pkg }, { it.label }, updated = { it.t }, locale = fa).map { it.pkg }
        assertEquals(listOf("a", "d", "c", "b"), upd)
        val size = ListSorting.sort(list, ListSorting.Mode.SIZE, emptySet(), { it.pkg }, { it.label }, size = { it.size }).map { it.pkg }
        assertEquals(listOf("a", "b", "c", "d"), size)
        assertEquals(ListSorting.Mode.NAME, ListSorting.parse("bogus"))
    }

    @Test
    fun v140InstalledTargetSdkAndDirection() {
        val inst = ListSorting.sort(list, ListSorting.Mode.INSTALLED, emptySet(), { it.pkg }, { it.label }, installed = { it.t * 10 }).map { it.pkg }
        assertEquals(listOf("d", "c", "b", "a"), inst)
        val sdk = ListSorting.sort(list, ListSorting.Mode.TARGET_SDK, emptySet(), { it.pkg }, { it.label }, targetSdk = { it.size.toInt() }).map { it.pkg }
        assertEquals(listOf("a", "b", "c", "d"), sdk)
        val sizeAsc = ListSorting.sort(list, ListSorting.Mode.SIZE, setOf("c"), { it.pkg }, { it.label }, size = { it.size }, descending = true).map { it.pkg }
        assertEquals(listOf("c", "d", "b", "a"), sizeAsc) // pinned first, then smallest first
        assertEquals(ListSorting.Mode.TARGET_SDK, ListSorting.parse("target_sdk"))
    }

    @Test
    fun v210SortBySourceApp() {
        val src = mapOf("a" to "Telegram", "b" to "Chrome", "c" to "Telegram", "d" to "Bale")
        val bySource = ListSorting.sort(list, ListSorting.Mode.SOURCE, emptySet(), { it.pkg }, { it.label }, source = { src.getValue(it.pkg) }, locale = Locale.ENGLISH).map { it.pkg }
        assertEquals("d", bySource.first())
        assertEquals("b", bySource[1])
        assertEquals(setOf("a", "c"), bySource.drop(2).toSet())
        val rev = ListSorting.sort(list, ListSorting.Mode.SOURCE, emptySet(), { it.pkg }, { it.label }, source = { src.getValue(it.pkg) }, locale = Locale.ENGLISH, descending = true).map { it.pkg }
        assertEquals("d", rev.last())
        assertEquals(ListSorting.Mode.SOURCE, ListSorting.parse("source"))
    }

    @Test
    fun searchMatchesNotes() {
        assertTrue(ListSorting.matches("work", "Telegram", "org.telegram", "Work account"))
        assertFalse(ListSorting.matches("home", "Telegram", "org.telegram", null))
        assertTrue(ListSorting.matches("  ", "x"))
    }
}
