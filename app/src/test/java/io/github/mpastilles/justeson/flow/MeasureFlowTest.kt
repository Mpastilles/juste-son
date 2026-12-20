// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.flow

import io.github.mpastilles.justeson.audio.MicVerdict
import io.github.mpastilles.justeson.measure.MeasureMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MeasureFlowTest {
    private val scale = ChartScale(40f, 10f, 1040f, 410f, -20.0, 15.0)

    @Test fun freqAxisEndsAndDecades() {
        assertEquals(40f, scale.xOf(20.0), 0.01f)
        assertEquals(1040f, scale.xOf(20000.0), 0.01f)
        // 200 Hz is one decade out of three: a third of the width
        assertEquals(40f + 1000f / 3f, scale.xOf(200.0), 0.1f)
        assertEquals(40f + 2000f / 3f, scale.xOf(2000.0), 0.1f)
    }

    @Test fun freqRoundTrip() {
        for (f in doubleArrayOf(20.0, 137.0, 1000.0, 8000.0)) assertEquals(f, scale.freqOf(scale.xOf(f)), f * 1e-4)
    }

    @Test fun dbAxis() {
        assertEquals(10f, scale.yOf(15.0), 0.01f)
        assertEquals(410f, scale.yOf(-20.0), 0.01f)
        assertEquals(10f + 400f * 15f / 35f, scale.yOf(0.0), 0.01f)
        assertEquals(-7.5, scale.dbOf(scale.yOf(-7.5)), 1e-4)
    }

    @Test fun dbRangeDefaultAndExpanded() {
        assertEquals(-20.0 to 15.0, ChartScale.dbRange(listOf(doubleArrayOf(-3.0, 4.0))))
        assertEquals(-25.0 to 20.0, ChartScale.dbRange(listOf(doubleArrayOf(-21.0, 16.5))))
        assertEquals(-30.0 to 20.0, ChartScale.dbRange(listOf(doubleArrayOf(-62.0, 31.0))))
    }

    @Test fun roomSlotsCountAndLabels() {
        for (n in 5..9) assertEquals(n, MeasurePlan.slots(MeasureMode.ROOM, n).size)
        assertEquals(5, MeasurePlan.slots(MeasureMode.ROOM, 2).size)
        assertEquals(9, MeasurePlan.slots(MeasureMode.ROOM, 20).size)
        val five = MeasurePlan.slots(MeasureMode.ROOM, 5).map { it.id }
        assertEquals(listOf(PositionId.CENTER, PositionId.LEFT, PositionId.RIGHT, PositionId.FRONT, PositionId.BACK), five)
        val seven = MeasurePlan.slots(MeasureMode.ROOM, 7)
        assertEquals(1, seven[5].elevation)
        assertEquals(-1, seven[6].elevation)
        assertTrue(seven[0].main && seven[0].defaultWeight == 2.0 && seven[1].defaultWeight == 1.0)
    }

    @Test fun carSlotsThreePerSeat() {
        val s = MeasurePlan.slots(MeasureMode.CAR, 9)
        assertEquals(6, s.size)
        assertEquals(3, s.count { it.id.name.startsWith("DRIVER") })
        assertEquals(3, s.count { it.id.name.startsWith("PASSENGER") })
        assertTrue(s.filter { it.id.name.startsWith("DRIVER") }.all { it.x < 0 })
    }

    @Test fun viewResultRule() {
        assertFalse(MeasurePlan.canViewResult(MeasureMode.ROOM, 2))
        assertTrue(MeasurePlan.canViewResult(MeasureMode.ROOM, 3))
        assertFalse(MeasurePlan.canViewResult(MeasureMode.CAR, 1))
        assertTrue(MeasurePlan.canViewResult(MeasureMode.CAR, 2))
    }

    @Test fun levelAdviceOkAndTooLoudOrQuiet() {
        assertEquals(LevelAdvice.OK, LevelGuide.advise(MicVerdict.LINEAR, -20.0, 12.0))
        assertEquals(LevelAdvice.RAISE, LevelGuide.advise(MicVerdict.TOO_QUIET, -50.0, 12.0))
        assertEquals(LevelAdvice.RAISE, LevelGuide.advise(MicVerdict.LINEAR, -40.0, 12.0))
        assertEquals(LevelAdvice.LOWER, LevelGuide.advise(MicVerdict.CLIPPING, -5.0, 8.0))
        assertEquals(LevelAdvice.LOWER, LevelGuide.advise(MicVerdict.LINEAR, -10.0, 12.0))
    }

    @Test fun levelAdviceLimiter() {
        assertEquals(LevelAdvice.LIMITER_LIGHT, LevelGuide.advise(MicVerdict.LIMITER_DETECTED, -20.0, 11.4))
        assertEquals(LevelAdvice.LIMITER_REDO, LevelGuide.advise(MicVerdict.LIMITER_DETECTED, -20.0, 9.0))
        assertEquals(LevelAdvice.RAISE, LevelGuide.advise(MicVerdict.LIMITER_DETECTED, -45.0, 11.5))
        assertEquals(LevelAdvice.INCONCLUSIVE, LevelGuide.advise(MicVerdict.INCONCLUSIVE, -20.0, 0.0))
    }

    @Test fun demoDataConsistent() {
        for (t in io.github.mpastilles.justeson.measure.TargetKind.values()) {
            val r = DemoData.roomResult(t)
            assertEquals(r.freqsHz.size, r.averageDb.size)
            assertEquals(r.freqsHz.size, r.predictedDb.size)
            assertTrue(r.rmsErrorAfterDb < r.rmsErrorBeforeDb)
            assertTrue(r.equalizerApoText.startsWith("Preamp:"))
        }
    }

    @Test fun lostSessionAfterProcessDeath() {
        MeasureSession.start(MeasureMode.ROOM, io.github.mpastilles.justeson.measure.TargetKind.ROOM, 5)
        assertFalse(MeasureSession.lost)
        MeasureSession.startDemo()
        assertFalse(MeasureSession.lost) // the demo has no points but is not lost
        // What a recreated process sees: the object is new, no points, no demo.
        MeasureSession.demo = false
        MeasureSession.entries = emptyList()
        assertTrue(MeasureSession.lost)
    }
}
