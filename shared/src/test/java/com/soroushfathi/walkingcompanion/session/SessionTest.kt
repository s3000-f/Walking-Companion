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
            .withSteps(1_234, 3_000)
        assertEquals(121, h.heartRate)
        assertEquals(2, h.hrCount)
        assertEquals(110, h.avgHeartRate)
        assertEquals(100, h.hrMin)
        assertEquals(121, h.hrMax)
        assertEquals(1_234L, h.steps)
        assertEquals(121, h.currentHeartRate(3_000 + Health.STALE_MS))
        assertNull("stale reading hidden", h.currentHeartRate(3_001 + Health.STALE_MS))
        assertNull("no readings, no average", Health().avgHeartRate)
    }

    @Test
    fun timelineRecordsEveryIntervalIncludingCutShort() {
        val s = Session().start(0, walk)
            .advance(walk)                  // walk 1 complete
            .rest(walk, rest).advance(walk + rest)
            .walk(walk + rest, walk)
            .end(walk + rest + 60_000)      // walk 2 cut short
        assertEquals(
            listOf(
                Interval(walk = true, start = 0, end = walk, complete = true),
                Interval(walk = false, start = walk, end = walk + rest, complete = true),
                Interval(walk = true, start = walk + rest, end = walk + rest + 60_000, complete = false),
            ),
            s.intervals,
        )
        assertEquals("partial walk not counted", 1, s.walksDone)
    }

    @Test
    fun stepsAreCreditedToTheWalkTheyHappenedIn() {
        // Walk 0-180s, rest 180-210s, walk 210-390s, then ended mid-rest.
        val s = Session().start(0, walk).advance(walk)
            .rest(walk, rest).advance(walk + rest)
            .walk(walk + rest, walk).advance(2 * walk + rest)
            .rest(2 * walk + rest, rest).end(2 * walk + rest + 10_000)
        val h = Health()
            .withSteps(100, 60_000).withSteps(200, 179_000)   // walk 1: 300
            .withSteps(20, 200_000)                           // rest: not a walk
            .withSteps(250, 300_000).withSteps(150, 389_000)  // walk 2: 400
            .withSteps(5, 395_000)                            // final rest
        assertEquals(725L, h.steps)
        assertEquals(listOf(300L, 400L), h.stepsPerWalk(s))
        assertEquals(Stats(min = 300, avg = 350, max = 400), h.stepsPerWalk(s).stats())
        assertNull("no walks, no stats", emptyList<Long>().stats())
    }

    @Test
    fun graphIsDownsampled() {
        var hr = Health()
        for (t in 0L..20_000L step 1_000) hr = hr.withHeartRate(90.0, t)
        assertEquals(listOf(0L, 5_000L, 10_000L, 15_000L, 20_000L), hr.hrSeries.map { it.at })
        assertEquals("stats still use every sample", 21, hr.hrCount)
    }

    @Test
    fun steadyOneSecondStepStreamIsSplitAtWalkBoundary() {
        // Real sensors report every ~1 s. Regression: merging readings once lumped a whole session together.
        val s = Session().start(0, 60_000).advance(60_000).rest(60_000, 15_000).advance(75_000)
            .walk(75_000, 60_000).advance(135_000).end(140_000)
        var h = Health()
        for (t in 1_000L..140_000L step 1_000) h = h.withSteps(2, t)
        assertEquals(280L, h.steps)
        assertEquals(listOf(120L, 120L), h.stepsPerWalk(s))
    }

    @Test
    fun screenOffBatchIsSharedAcrossItsSpan() {
        // Real Galaxy Watch 5 Pro log (2026-11-30, screen off): the watch sent each walk's steps as ONE reading
        // whose end fell ~2 s after the walk ended. Regression: crediting by end time gave every walk 0 steps.
        val t0 = 95_650_893L
        val s = Session().start(t0, 60_000).advance(t0 + 60_000)
            .rest(95_713_759, 30_000).advance(95_743_759)
            .walk(95_746_149, 60_000).advance(95_806_149).end(95_813_617)
        val h = Health()
            .withSteps(81, start = 95_652_977, at = 95_712_871)
            .withSteps(92, start = 95_746_199, at = 95_808_131)
            .withSteps(1, at = 95_809_362) // single reading after the last walk
        assertEquals(174L, h.steps)
        assertEquals(listOf(78L, 89L), h.stepsPerWalk(s))
    }
}
