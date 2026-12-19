// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.flow

import io.github.mpastilles.justeson.measure.DefaultRoomAnalyzer
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.PointConfig
import io.github.mpastilles.justeson.measure.PointResult
import io.github.mpastilles.justeson.measure.RoomAnalyzer
import io.github.mpastilles.justeson.measure.TargetKind

/** Un point de la session : résultat (null = pas encore mesuré) et poids. */
class PointEntry(val slot: PointSlot) {
    var result: PointResult? = null
    var weight: Double = slot.defaultWeight
    val valid: Boolean get() = result?.ok == true
    val failed: Boolean get() = result?.ok == false
}

/** État de la mesure en cours, gardé en mémoire (pas de persistance au sprint 2). */
object MeasureSession {
    var mode: MeasureMode = MeasureMode.ROOM
    var target: TargetKind = TargetKind.ROOM
    var config: PointConfig = PointConfig()
    var entries: List<PointEntry> = emptyList()
    var analyzer: RoomAnalyzer = DefaultRoomAnalyzer()
    var demo: Boolean = false

    fun start(mode: MeasureMode, target: TargetKind, roomPoints: Int) {
        this.mode = mode
        this.target = target
        config = PointConfig()
        analyzer = DefaultRoomAnalyzer()
        demo = false
        entries = MeasurePlan.slots(mode, roomPoints).map { PointEntry(it) }
    }

    fun startDemo() {
        mode = MeasureMode.ROOM
        target = TargetKind.ROOM
        entries = emptyList()
        analyzer = DemoData.DemoAnalyzer()
        demo = true
    }

    val validCount: Int get() = entries.count { it.valid }
}
