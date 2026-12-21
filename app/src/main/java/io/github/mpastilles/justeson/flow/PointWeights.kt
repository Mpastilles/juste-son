// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.flow

import java.util.Locale

/**
 * Weights of the measuring points (D52). By default they are fixed: 2 for the main seat, 1 for the others
 * ([PointSlot.defaultWeight]), so that two measurements of the same place are computed the same way. The expert
 * option lets the user change them; the weights used are then saved with the profile, by position, and the
 * verification measurement takes them back so that "before" and "after" are averaged alike.
 */
object PointWeights {
    /** Weights of the session, by position name. */
    fun of(entries: List<PointEntry>): Map<String, Double> = entries.associate { it.slot.id.name to it.weight }

    /** True if every position has its default weight (nothing worth showing). */
    fun allDefault(weights: Map<String, Double>): Boolean = weights.all { (k, w) ->
        val slot = slotOf(k) ?: return@all true
        w == slot.defaultWeight
    }

    /** Weights for a new session: the saved one of each position if known and valid, else its default weight. */
    fun restore(slots: List<PointSlot>, saved: Map<String, Double>?): List<Double> =
        slots.map { s -> saved?.get(s.id.name)?.takeIf { valid(it) } ?: s.defaultWeight }

    /** Line of the profile file: "CENTER:2,LEFT:1" (positions in the order given, [Locale.ROOT]). */
    fun encode(weights: Map<String, Double>): String =
        weights.entries.joinToString(",") { (k, w) -> k + ":" + String.format(Locale.ROOT, "%s", w) }

    /** Reads [encode]; null if any part is unreadable (the profile then has no saved weights: defaults). */
    fun decode(text: String): Map<String, Double>? = runCatching {
        if (text.isBlank()) return null
        val out = LinkedHashMap<String, Double>()
        for (part in text.split(',')) {
            val i = part.indexOf(':')
            require(i > 0)
            val w = part.substring(i + 1).toDouble()
            require(valid(w) && slotOf(part.substring(0, i)) != null)
            out[part.substring(0, i)] = w
        }
        out
    }.getOrNull()

    private fun valid(w: Double) = w.isFinite() && w > 0.0 && w <= 10.0

    private fun slotOf(name: String): PointSlot? {
        val id = runCatching { PositionId.valueOf(name) }.getOrNull() ?: return null
        return MeasurePlan.allSlots().firstOrNull { it.id == id }
    }
}
