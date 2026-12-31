package com.scaletape

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JobTest {
    private val run = Run(1, Offset(10f, 20f), Offset(154f, 20f), 144f) // 1" on paper

    @Test fun jsonRoundTrips() {
        val job = Job("id1", "Smith \"kitchen\"", "1/8\" = 1'", page = 2, updated = 123L, created = 100L, runs = listOf(run, run.copy(page = 0, room = "Kitchen"), run.copy(room = "", roomManual = true)), rooms = listOf("Pantry", "Office"))
        assertEquals(job, jobFromJson(job.toJson()))
    }

    @Test fun penTapAddsThenFinishesOnTheLastPoint() {
        val a = Offset(0f, 0f); val b = Offset(100f, 0f)
        fun tap(chain: List<Offset>, p: Offset, calibrating: Boolean = false) = penTap(chain, p, gap = 12f, calibrating)
        assertEquals(PenTap.ADD, tap(emptyList(), a))
        assertEquals(PenTap.IGNORE, tap(listOf(a), Offset(5f, 5f))) // double tap on the first point
        assertEquals(PenTap.ADD, tap(listOf(a), b))
        assertEquals(PenTap.FINISH, tap(listOf(a, b), Offset(105f, 5f)))
        assertEquals(PenTap.ADD, tap(listOf(a, b), a)) // back to the first point closes the shape, it doesn't finish
        assertEquals(PenTap.ADD, tap(listOf(a, b), Offset(112f, 0f))) // exactly the gap away
        assertEquals(PenTap.IGNORE, tap(listOf(a), a, calibrating = true))
        assertEquals(PenTap.ADD, tap(listOf(a), b, calibrating = true))
    }

    @Test fun distanceToRun() {
        assertEquals(10f, run.distanceTo(Offset(82f, 30f)), 1e-4f) // beside the middle
        assertEquals(10f, run.distanceTo(Offset(0f, 20f)), 1e-4f) // past the start: to the endpoint, not the line
        assertEquals(5f, Run(0, Offset(1f, 1f), Offset(1f, 1f), 72f).distanceTo(Offset(4f, 5f)), 1e-4f) // zero-length
    }

    @Test fun midPointIsInPdfPoints() {
        assertEquals(Offset(41f, 10f), run.midPoints()) // (82, 20) px at 144 ppi = 2x points
    }

    @Test fun renameAndMergeRooms() {
        val job = Job(
            "i", "n",
            runs = listOf(run.copy(room = "Bath"), run.copy(room = "Kitchen"), run.copy(room = "Bath")),
            rooms = listOf("Bath", "Pantry"),
        )
        val renamed = job.renameRoom("Bath", "Master Bath")
        assertEquals(listOf("Master Bath", "Kitchen", "Master Bath"), renamed.runs.map { it.room })
        assertEquals(listOf(true, false, true), renamed.runs.map { it.roomManual }) // only the moved runs
        assertEquals(listOf("Master Bath", "Pantry"), renamed.rooms)

        val merged = renamed.renameRoom("Master Bath", "Kitchen")
        assertEquals(listOf("Kitchen", "Kitchen", "Kitchen"), merged.runs.map { it.room })
        assertEquals(listOf("Kitchen", "Pantry"), merged.rooms) // no duplicate, old name gone
    }

    @Test fun macRoomColorsLoadAndFollowRenames() {
        val job = jobFromJson(Job("i", "n").toJson().dropLast(1) + ",\"roomColors\":{\"Bath\":3754411,\"Kitchen\":4431943}}")
        assertEquals(mapOf("Bath" to 0x3949ABL, "Kitchen" to 0x43A047L), job.roomColors)
        assertEquals(job, jobFromJson(job.toJson()))
        assertEquals(mapOf("Master Bath" to 0x3949ABL, "Kitchen" to 0x43A047L), job.renameRoom("Bath", "Master Bath").roomColors)
        assertEquals(mapOf("Kitchen" to 0x43A047L), job.renameRoom("Bath", "Kitchen").roomColors) // a merge keeps the target's
        assertEquals(false, Job("i", "n").toJson().contains("roomColors")) // the Mac omits it when empty too
    }

    @Test fun olderSavesWithoutCreatedUseUpdated() {
        val old = Job("i", "n", updated = 500L).toJson().replace(Regex(",?\"created\":\\d+"), "")
        assertEquals(500L, jobFromJson(old).created)
        assertEquals(true, jobFromJson(old.replace(Regex(",?\"scaleSet\":\\w+"), "")).scaleSet)
        assertEquals(false, jobFromJson(Job("i", "n", scaleSet = false).toJson()).scaleSet)
        assertEquals(null, jobFromJson(old).foundScale)
        assertEquals("1/8\" = 1'", jobFromJson(Job("i", "n", foundScale = "1/8\" = 1'").toJson()).foundScale)
    }

    @Test fun totals() {
        assertEquals(96.0, Job("i", "n", "1/4\" = 1'", runs = listOf(run, run)).totalInches()!!, 1e-9)
        assertNull(Job("i", "n", "nonsense", runs = listOf(run)).totalInches())
    }

    // An L: 144 px right (1" on paper), then 144 px down (1"). At 1/4" = 1' that is 48" + 48".
    private val corner = run.copy(extra = listOf(Offset(154f, 164f)))

    @Test fun chainedRunSumsSegments() {
        assertEquals(96.0, corner.inches(parseScale("1/4\" = 1'")!!), 1e-9)
        assertEquals(10f, corner.distanceTo(Offset(164f, 100f)), 1e-4f) // beside the second segment
        assertEquals(Offset(154f, 164f), corner.points().last())
    }

    @Test fun chainedRunRoundTripsAndOldSavesLoad() {
        val job = Job("i", "n", runs = listOf(corner, run))
        assertEquals(job, jobFromJson(job.toJson()))
        assertEquals(emptyList<Offset>(), jobFromJson(job.toJson()).runs[1].extra) // no "pts" key when not chained
    }

    @Test fun withPointMovesOneNode() {
        assertEquals(Offset(0f, 0f), corner.withPoint(0, Offset(0f, 0f)).a)
        assertEquals(Offset(0f, 0f), corner.withPoint(1, Offset(0f, 0f)).b)
        assertEquals(corner.copy(extra = listOf(Offset(1f, 2f))), corner.withPoint(2, Offset(1f, 2f)))
        assertEquals(Offset(154f, 164f), corner.withPoint(0, Offset(0f, 0f)).points().last()) // others untouched
    }

    @Test fun insertAndRemoveNode() {
        val r = Run(0, Offset(0f, 0f), Offset(100f, 0f), 72f)
        val grown = r.withInserted(Offset(30f, 9f))
        assertEquals(3, grown.points().size)
        assertEquals(30f, grown.points()[1].x, 0.01f)
        assertEquals(0f, grown.points()[1].y, 0.01f)
        assertEquals(r, grown.withoutPoint(1))
        assertEquals(r, r.withoutPoint(0)) // keeps two points
        assertEquals(r, r.withInserted(Offset(130f, 5f))) // past the end: would duplicate the endpoint
        assertEquals(r, r.withInserted(Offset(5f, 5f), minGap = 8f)) // too close to a node
    }
}
