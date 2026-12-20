// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import io.github.mpastilles.justeson.measure.DefaultRoomAnalyzer
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/** Errors the user may read carry a reason (translated by UiMessages.error), no French text (D44). */
class AppErrorTest {
    @Test fun `no usable point is a reason, not a French message`() {
        try {
            DefaultRoomAnalyzer().analyse(emptyList(), TargetKind.ROOM, MeasureMode.ROOM)
            fail("exception expected")
        } catch (e: AppError) {
            assertEquals(AppError.Reason.NO_USABLE_POINT, e.reason)
        }
    }
}
