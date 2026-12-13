package com.milad.micloner.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.3.1: smaller, calmer bubbles that keep the building screen's icon/title area clear. */
class V231Test {

    @Test
    fun bubbleSizesAreCapped() {
        val b = BubbleField.BUBBLES
        assertTrue(b.size <= 9 && b.size == BubbleField.MAX)
        // nothing wider than ~60 % of the short side, even at the top of its breathing
        for (bb in b) assertTrue("diameter ${bb.r * 2}", bb.r * 2 * (1 + bb.breathe) <= 0.62f)
        assertTrue(b.count { it.r * 2 in 0.55f..0.60f } >= 2)
        assertTrue(b.count { it.r * 2 in 0.22f..0.35f } >= 3)
        assertEquals(2, b.count { it.r * 2 in 0.10f..0.14f })
        assertTrue(b.all { it.tone in 0..2 })
        assertTrue(b.any { it.tone != 0 })
    }

    @Test
    fun bubblesStayToTheEdges() {
        // no bubble rests in the upper middle where the building screen shows the icons and the title
        for (bb in BubbleField.BUBBLES) assertTrue(BubbleField.centerFade(bb.x, bb.y, bb.r) > 0.95f)
    }

    @Test
    fun centerFadeIsSoft() {
        assertEquals(BubbleField.ZONE_MIN, BubbleField.centerFade(BubbleField.ZONE_X, BubbleField.ZONE_Y, 0.1f), 1e-4f)
        assertEquals(1f, BubbleField.centerFade(0.02f, 0.95f, 0.1f), 1e-4f)
        // monotonic: farther away never fades more
        var last = 0f
        var y = BubbleField.ZONE_Y
        while (y < 1f) {
            val f = BubbleField.centerFade(0.5f, y, 0.1f)
            assertTrue(f >= last - 1e-6f)
            assertTrue(f in BubbleField.ZONE_MIN..1f)
            last = f; y += 0.01f
        }
    }
}
