// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.flow

import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.PointResult
import io.github.mpastilles.justeson.measure.TargetKind
import org.junit.Assert.assertEquals
import org.junit.Test

/** D47: 3 sweeps per point, 4 after a point whose SNR came close to the threshold; a new measurement starts at 3. */
class SweepsPerPointTest {
    private fun result(sweepSnrDb: Double) =
        PointResult(true, emptyList(), "", doubleArrayOf(100.0), doubleArrayOf(0.0), 30.0, -10.0, 0.2, 100.0, 0.0, sweepSnrDb = sweepSnrDb)

    @Test fun `quiet then noisy then quiet again`() {
        MeasureSession.start(MeasureMode.ROOM, TargetKind.ROOM, 3)
        assertEquals(3, MeasureSession.pointConfig().sweepsPerPoint)
        MeasureSession.noteResult(result(26.0))
        assertEquals(3, MeasureSession.pointConfig().sweepsPerPoint)
        MeasureSession.noteResult(result(19.7))
        assertEquals(4, MeasureSession.pointConfig().sweepsPerPoint)
        // A point without signal (NaN) keeps the previous choice.
        MeasureSession.noteResult(result(Double.NaN))
        assertEquals(4, MeasureSession.pointConfig().sweepsPerPoint)
        MeasureSession.noteResult(result(27.0))
        assertEquals(3, MeasureSession.pointConfig().sweepsPerPoint)
        // The level of the sweep is never changed by this rule.
        assertEquals(-18.0, MeasureSession.pointConfig().sweepPeakDbfs, 1e-9)
    }

    @Test fun `a new measurement starts again at 3`() {
        MeasureSession.start(MeasureMode.ROOM, TargetKind.ROOM, 3)
        MeasureSession.noteResult(result(18.0))
        assertEquals(4, MeasureSession.pointConfig().sweepsPerPoint)
        MeasureSession.start(MeasureMode.ROOM, TargetKind.ROOM, 3)
        assertEquals(3, MeasureSession.pointConfig().sweepsPerPoint)
    }
}
