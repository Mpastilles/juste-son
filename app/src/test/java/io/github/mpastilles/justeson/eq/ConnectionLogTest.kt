// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionLogTest {
    @Test fun devicesAreNumberedWithoutTheirAddress() {
        val log = ConnectionLog()
        assertEquals("BT1", log.alias("0A:1B:2C:3D:52:06"))
        assertEquals("BT2", log.alias("0A:1B:2C:3D:11:22"))
        assertEquals("BT1", log.alias("XX:XX:XX:XX:52:06")) // masked by Android: same device
        assertEquals("BT1", log.alias("0a:1b:2c:3d:52:06"))
        assertEquals("BT?", log.alias(null))
        log.add("music link ${log.alias("0A:1B:2C:3D:52:06")} connected", 0)
        val text = log.dump().single()
        assertTrue(text.endsWith("music link BT1 connected"))
        assertFalse(text.contains("52:06") || text.contains("0A:1B"))
    }

    @Test fun onlyTheMostRecentLinesAreKept() {
        val log = ConnectionLog(capacity = 3)
        for (i in 1..5) log.add("event $i", i.toLong())
        assertEquals(listOf("event 3", "event 4", "event 5"), log.dump().map { it.substring(it.indexOf("event")) })
    }
}
