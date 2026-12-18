// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.safety

import java.time.LocalTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietHoursTest {
    @Test fun `21h59 n'est pas calme`() = assertFalse(isQuietHours(LocalTime.of(21, 59)))
    @Test fun `22h00 est calme`() = assertTrue(isQuietHours(LocalTime.of(22, 0)))
    @Test fun `minuit est calme`() = assertTrue(isQuietHours(LocalTime.MIDNIGHT))
    @Test fun `6h59 est calme`() = assertTrue(isQuietHours(LocalTime.of(6, 59)))
    @Test fun `7h00 n'est pas calme`() = assertFalse(isQuietHours(LocalTime.of(7, 0)))
    @Test fun `midi n'est pas calme`() = assertFalse(isQuietHours(LocalTime.NOON))
}
