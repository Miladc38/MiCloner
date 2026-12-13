package com.milad.micloner.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.3.0: clones uninstalled outside Mi Cloner leave the list; the bubble backdrop stays calm and composed. */
class V230Test {

    // ---- CloneReconcile ------------------------------------------------------------------------------------------

    @Test
    fun uninstalledOutsideIsRemoved() {
        val installed = setOf("a.clone1", "b.clone1")
        val p = CloneReconcile.plan(
            records = listOf("a.clone1", "b.clone1", "c.clone1"),
            seen = setOf("a.clone1", "b.clone1", "c.clone1"),
            busy = emptySet(),
        ) { it in installed }
        assertEquals(setOf("c.clone1"), p.remove)
        assertEquals(setOf("a.clone1", "b.clone1"), p.seen)
    }

    @Test
    fun neverSeenInstalledIsKept() {
        // restored from a backup on a new phone, or uninstalled by Mi Cloner itself to rebuild: "not installed" stays
        val p = CloneReconcile.plan(listOf("restored.clone1", "x.clone2"), seen = setOf("x.clone2"), busy = emptySet()) { it == "x.clone2" }
        assertTrue(p.remove.isEmpty())
        assertEquals(setOf("x.clone2"), p.seen)
    }

    @Test
    fun installedRecordsBecomeSeen() {
        val p = CloneReconcile.plan(listOf("new.clone1"), seen = emptySet(), busy = emptySet()) { true }
        assertTrue(p.remove.isEmpty())
        assertEquals(setOf("new.clone1"), p.seen)
    }

    @Test
    fun busyPackageIsNeverRemovedMidBuild() {
        // a rebuild that uninstalls first (new key) or is being installed right now
        val p = CloneReconcile.plan(listOf("k.clone1"), seen = setOf("k.clone1"), busy = setOf("k.clone1")) { false }
        assertTrue(p.remove.isEmpty())
        assertEquals(setOf("k.clone1"), p.seen)
    }

    @Test
    fun seenSetIsPrunedToRecords() {
        val p = CloneReconcile.plan(listOf("a.clone1"), seen = setOf("a.clone1", "gone.clone1", "deleted.clone3"), busy = emptySet()) { true }
        assertEquals(setOf("a.clone1"), p.seen)
        assertTrue(p.remove.isEmpty())
    }

    @Test
    fun duplicatesAndBlanksAreHarmless() {
        val p = CloneReconcile.plan(listOf("a.clone1", "a.clone1", ""), seen = setOf("a.clone1"), busy = emptySet()) { false }
        assertEquals(setOf("a.clone1"), p.remove)
        assertTrue(p.seen.isEmpty())
    }

    @Test
    fun emptyInputs() {
        val p = CloneReconcile.plan(emptyList(), seen = setOf("x"), busy = emptySet()) { false }
        assertTrue(p.remove.isEmpty()); assertTrue(p.seen.isEmpty())
    }

    @Test
    fun broadcastDecision() {
        val seen = setOf("a.clone1")
        assertTrue(CloneReconcile.shouldRemove("a.clone1", hasRecord = true, seen = seen, busy = emptySet(), installed = false))
        assertFalse(CloneReconcile.shouldRemove("a.clone1", hasRecord = true, seen = seen, busy = emptySet(), installed = true))
        assertFalse(CloneReconcile.shouldRemove("a.clone1", hasRecord = true, seen = seen, busy = setOf("a.clone1"), installed = false))
        assertFalse(CloneReconcile.shouldRemove("a.clone1", hasRecord = false, seen = seen, busy = emptySet(), installed = false))
        assertFalse(CloneReconcile.shouldRemove("b.clone1", hasRecord = true, seen = seen, busy = emptySet(), installed = false))
    }

    @Test
    fun upgradeSeedTrustsInstalledAndBuiltHere() {
        val s = CloneReconcile.seed(listOf("inst.clone1", "built.clone1", "restored.clone1"), builtHere = setOf("built.clone1", "other")) { it == "inst.clone1" }
        assertEquals(setOf("inst.clone1", "built.clone1"), s)
        // after seeding, a ghost built here and uninstalled outside earlier is cleaned; the restored one stays
        val p = CloneReconcile.plan(listOf("inst.clone1", "built.clone1", "restored.clone1"), s, emptySet()) { it == "inst.clone1" }
        assertEquals(setOf("built.clone1"), p.remove)
    }

    // ---- BubbleField ---------------------------------------------------------------------------------------------

    @Test
    fun bubbleLayoutIsCappedAndComposed() {
        val b = BubbleField.BUBBLES
        assertTrue(b.size in 6..BubbleField.MAX)
        // a few huge ones (diameter ≥ 50 % of the short side) and several medium ones (25–35 %)
        assertTrue(b.count { it.r * 2 >= 0.5f } >= 3)
        assertTrue(b.count { it.r * 2 in 0.2f..0.36f } >= 3)
        b.forEach { assertTrue(it.weight in 0.6f..1.2f) }
    }

    @Test
    fun bubblesDriftSlowly() {
        for (bb in BubbleField.BUBBLES) {
            assertTrue("periods 20–60 s", bb.px in 20f..60f && bb.py in 20f..60f && bb.pr in 20f..60f)
            // never faster than ~2 % of the screen per second: calm, almost breathing
            assertTrue(BubbleField.maxSpeed(bb) < 0.02f)
            assertTrue(bb.breathe in 0.01f..0.06f)
        }
    }

    @Test
    fun bubbleMotionIsDeterministicAndBounded() {
        val bb = BubbleField.BUBBLES[1]
        assertEquals(BubbleField.x(bb, 12.5f), BubbleField.x(bb, 12.5f), 0f)
        var t = 0f
        while (t < 120f) {
            assertTrue(kotlin.math.abs(BubbleField.x(bb, t) - bb.x) <= bb.ax + 1e-5f)
            assertTrue(kotlin.math.abs(BubbleField.y(bb, t) - bb.y) <= bb.ay + 1e-5f)
            val r = BubbleField.radius(bb, t)
            assertTrue(r in bb.r * (1 - bb.breathe) - 1e-5f..bb.r * (1 + bb.breathe) + 1e-5f)
            t += 0.37f
        }
        // it does move noticeably over ~30 s
        assertTrue(kotlin.math.abs(BubbleField.x(bb, 30f) - BubbleField.x(bb, 0f)) + kotlin.math.abs(BubbleField.y(bb, 30f) - BubbleField.y(bb, 0f)) > 0.01f)
    }
}
