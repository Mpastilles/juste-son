// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.eq

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Short history of the connections and of what the correction did at that moment, for the bug report
 * (`ReportInfo`): on a phone that cannot be read with adb, it is the only way to see the exact order.
 *
 * In memory only, never written to a file: it is lost when the app stops. No name and no address: Bluetooth
 * devices are numbered in their order of appearance ("BT1", "BT2"…). Pure, testable on the JVM.
 */
class ConnectionLog(private val capacity: Int = 200) {
    private val lines = ArrayDeque<Pair<Long, String>>()
    private val aliases = LinkedHashMap<String, String>()

    @Synchronized fun add(text: String, nowMs: Long = System.currentTimeMillis()) {
        if (lines.size >= capacity) lines.removeFirst()
        lines.addLast(nowMs to text)
    }

    /**
     * Number of a Bluetooth device. Only the last two bytes tell devices apart: the ones Android leaves readable
     * when it masks the address, so that a masked and a full address give the same number.
     */
    @Synchronized fun alias(address: String?): String {
        val tail = address?.trim()?.uppercase()?.takeLast(5).orEmpty()
        if (tail.isEmpty()) return "BT?"
        return aliases.getOrPut(tail) { "BT${aliases.size + 1}" }
    }

    @Synchronized fun dump(): List<String> {
        val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT)
        return lines.map { (t, s) -> "${time.format(Date(t))} $s" }
    }

    companion object {
        /** History of this process. */
        val shared = ConnectionLog()
    }
}
