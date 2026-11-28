package com.soroushfathi.walkingcompanion.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionTest {
    private val walk = 180_000L
    private val rest = 30_000L

    @Test
    fun fullCycle() {
        var s = Session().start(now = 1_000, walkMs = walk)
        assertEquals(Phase.WALK, s.phase)
        assertEquals(walk, s.remainingMs(1_000))
        assertEquals(1f, s.progress(1_000))

        assertEquals(0.25f, s.progress(1_000 + walk * 3 / 4), 0.0001f)

        s = s.advance(1_000 + walk - 1)
        assertEquals("not over yet", Phase.WALK, s.phase)
        assertEquals(1L, s.remainingMs(1_000 + walk - 1))

        s = s.advance(1_000 + walk)
        assertEquals(Phase.WALK_DONE, s.phase)
        assertEquals(1, s.walksDone)
        assertEquals(0L, s.remainingMs(1_000 + walk))

        s = s.rest(now = 200_000, restMs = rest).advance(230_000)
        assertEquals(Phase.REST_DONE, s.phase)

        s = s.walk(now = 240_000, walkMs = walk)
        assertEquals(Phase.WALK, s.phase)
        assertEquals(240_000 + walk, s.intervalEndsAt)

        s = s.end(300_000)
        assertEquals(Phase.FINISHED, s.phase)
        assertEquals(299_000L, s.totalMs(999_999))
        assertFalse(s.isActive)
    }

    @Test
    fun totalTimerRunsWhileWaitingForTap() {
        val s = Session().start(0, walk).advance(walk)
        assertEquals(Phase.WALK_DONE, s.phase)
        assertEquals(500_000L, s.totalMs(500_000))
    }

    @Test
    fun doubleTapsAndOutOfOrderActionsAreIgnored() {
        val walking = Session().start(0, walk)
        assertEquals("start while active", walking, walking.start(5_000, walk))
        assertEquals("rest before walk ends", walking, walking.rest(5_000, rest))
        assertEquals("walk while walking", walking, walking.walk(5_000, walk))

        val resting = walking.advance(walk).rest(walk + 1_000, rest)
        assertEquals("second rest tap", resting, resting.rest(walk + 2_000, rest))

        assertEquals("end when idle", Session(), Session().end(10))
    }

    @Test
    fun canStartAgainAfterFinishing() {
        val finished = Session().start(0, walk).end(10_000)
        val again = finished.start(50_000, walk)
        assertEquals(Phase.WALK, again.phase)
        assertEquals(0, again.walksDone)
        assertTrue(again.isActive)
        assertEquals(0L, again.totalMs(50_000))
    }

    @Test
    fun healthModeIsFixedPerSession() {
        val s = Session().start(0, walk, tracksHealth = true)
        assertTrue(s.tracksHealth)
        assertTrue("survives transitions", s.advance(walk).rest(walk, rest).end(walk + 1).tracksHealth)
        assertFalse("simple mode by default", Session().start(0, walk).tracksHealth)
    }

    @Test
    fun heartRateStats() {
        val h = Health()
            .withHeartRate(0.0, 1_000) // no sensor lock yet: ignored
            .withHeartRate(100.4, 2_000)
            .withHeartRate(120.6, 3_000)
            .withSteps(1_234)
        assertEquals(121, h.heartRate)
        assertEquals(2, h.hrCount)
        assertEquals(110, h.avgHeartRate)
        assertEquals(121, h.hrMax)
        assertEquals(1_234L, h.steps)
        assertEquals(121, h.currentHeartRate(3_000 + Health.STALE_MS))
        assertNull("stale reading hidden", h.currentHeartRate(3_001 + Health.STALE_MS))
        assertNull("no readings, no average", Health().avgHeartRate)
    }
}
