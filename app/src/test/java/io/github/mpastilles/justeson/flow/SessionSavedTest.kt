// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.flow

import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import org.junit.Assert.assertFalse
import org.junit.Test

/** D68: a new measurement never inherits the "saved" mark, or its points could be left without a warning. */
class SessionSavedTest {
    @Test fun aNewMeasurementIsNotSaved() {
        MeasureSession.saved = true
        MeasureSession.start(MeasureMode.ROOM, TargetKind.ROOM, 7)
        assertFalse(MeasureSession.saved)
    }
}
