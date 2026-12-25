// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.measure

import org.junit.Assert.assertEquals
import org.junit.Test

class MeasureJournalTest {
    @Test fun curveIsReadEverySixthOfOctaveWithinItsRange() =
        assertEquals("40:-3.0 45:-3.0 50:-3.0", MeasureJournal.curve(doubleArrayOf(39.0, 52.0), doubleArrayOf(-3.0, -3.0)))

    @Test fun curveWithoutDataIsNotInvented() =
        assertEquals("none", MeasureJournal.curve(doubleArrayOf(), doubleArrayOf()))
}
