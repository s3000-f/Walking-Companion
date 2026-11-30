package com.soroushfathi.walkingcompanion.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    // Session runs on the elapsedRealtime clock starting at 1,000,000 ms after boot.
    private val t0 = 1_000_000L
    private val walk = 60_000L
    private val rest = 15_000L

    private fun finishedSession() = Session().start(t0, walk, tracksHealth = true)
        .advance(t0 + walk).rest(t0 + walk, rest).advance(t0 + walk + rest)
        .walk(t0 + walk + rest, walk).advance(t0 + 2 * walk + rest)
        .end(t0 + 2 * walk + rest + 5_000)

    private fun health(): Health {
        var h = Health()
        for (t in 1_000L..140_000L step 1_000) h = h.withSteps(2, t0 + t).withHeartRate(90.0 + t / 10_000, t0 + t)
        return h
    }

    @Test
    fun recordUsesTimesRelativeToSessionStart() {
        val s = finishedSession()
        val end = t0 + 2 * walk + rest + 5_000
        val wallAtEnd = 1_764_350_000_000L
        val r = SessionRecord.from(s, health(), wallNow = wallAtEnd, elapsedNow = end)

        assertEquals("wall start = wall end - duration", wallAtEnd - (end - t0), r.startedAtWall)
        assertEquals(end - t0, r.durationMs)
        assertEquals(2, r.walks)
        assertEquals(listOf(Span(walk, walk + rest)), r.rests)
        assertEquals("first sample 1 s in, not an elapsedRealtime value", 1_000L, r.hrSeries.first().at)
        assertEquals(listOf(120L, 120L), r.stepsPerWalk)
        assertEquals(280L, r.steps)
        assertEquals(90, r.hrMin)
        assertEquals(104, r.hrMax)
    }

    @Test
    fun simpleSessionHasNoHealthNumbers() {
        val s = Session().start(0, walk).end(10_000)
        val r = SessionRecord.from(s, Health(), wallNow = 50_000, elapsedNow = 10_000)
        assertFalse(r.tracksHealth)
        assertNull("no fake 0 bpm", r.hrMin)
        assertNull(r.hrAvg)
        assertNull(r.steps)
    }

    @Test
    fun recordAndLiveSnapshotSurviveJsonRoundTrip() {
        val r = SessionRecord.from(finishedSession(), health(), 1_764_350_000_000L, t0 + 200_000)
        assertEquals(r, historyJson.decodeFromString<SessionRecord>(historyJson.encodeToString(r)))

        val live = LiveSnapshot(Session().start(t0, walk, tracksHealth = true), health(), bootWallMs = 42)
        assertEquals(live, historyJson.decodeFromString<LiveSnapshot>(historyJson.encodeToString(live)))
    }

    @Test
    fun filesFromOtherAppVersionsStillLoad() {
        val json = """{"startedAtWall":1,"durationMs":2,"walks":0,"tracksHealth":false,"someFutureField":true}"""
        assertEquals(2L, historyJson.decodeFromString<SessionRecord>(json).durationMs)
    }

    @Test
    fun rebootIsDetected() {
        val boot = bootWallMs(wallNow = 10_000_000, elapsedNow = 4_000_000)
        assertTrue("same boot, clock nudged by NTP", sameBoot(boot, boot + 2_000))
        assertFalse("rebooted an hour later", sameBoot(boot, boot + 3_600_000))
    }

    // The watch sends records to the phone as this JSON; a v1.0 watch record has no device field.
    @Test
    fun syncedRecordKeepsDeviceAndV1RecordsHaveNone() {
        val r = SessionRecord.from(finishedSession(), health(), wallNow = 1_700_000_000_000, elapsedNow = t0 + 200_000)
            .copy(device = "SM-R920")
        assertEquals("SM-R920", historyJson.decodeFromString<SessionRecord>(historyJson.encodeToString(r)).device)
        val v1 = """{"startedAtWall":1,"durationMs":2,"walks":0,"tracksHealth":false}"""
        assertNull(historyJson.decodeFromString<SessionRecord>(v1).device)
    }

    // A live session saved by v1.1 has step points without a start; they load as point readings.
    @Test
    fun v11StepPointsLoadAsPointReadings() {
        assertEquals(StepPoint(at = 5, count = 2, start = 5), historyJson.decodeFromString<StepPoint>("""{"at":5,"count":2}"""))
    }
}
