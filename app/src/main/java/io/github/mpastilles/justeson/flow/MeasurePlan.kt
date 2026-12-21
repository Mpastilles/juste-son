// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.flow

import io.github.mpastilles.justeson.audio.MicVerdict
import io.github.mpastilles.justeson.measure.MeasureMode

/** Possible measurement positions (the displayed label is chosen by the interface). */
enum class PositionId {
    // Room
    CENTER, LEFT, RIGHT, FRONT, BACK, HIGH, LOW, HIGH_LEFT, LOW_RIGHT,
    // Car
    DRIVER_CENTER, DRIVER_LEFT, DRIVER_RIGHT, PASSENGER_CENTER, PASSENGER_LEFT, PASSENGER_RIGHT,
}

/**
 * A point to measure. [x] and [y]: position on the diagram, from −1 to 1 (positive y = forward,
 * hence towards the top of the screen). [elevation]: −1 lower, 0 ear level, 1 higher.
 */
data class PointSlot(
    val id: PositionId,
    val x: Float,
    val y: Float,
    val elevation: Int = 0,
    /** Main seat: suggested weight of 2. */
    val main: Boolean = false,
) {
    val defaultWeight: Double get() = if (main) 2.0 else 1.0
}

object MeasurePlan {
    const val ROOM_MIN_POINTS = 5
    const val ROOM_MAX_POINTS = 9
    const val ROOM_DEFAULT_POINTS = 7
    const val CAR_POINTS = 6
    val WEIGHTS = doubleArrayOf(0.5, 1.0, 2.0)

    private val ROOM_ALL = listOf(
        PointSlot(PositionId.CENTER, 0f, 0f, main = true),
        PointSlot(PositionId.LEFT, -0.65f, 0f),
        PointSlot(PositionId.RIGHT, 0.65f, 0f),
        PointSlot(PositionId.FRONT, 0f, 0.65f),
        PointSlot(PositionId.BACK, 0f, -0.65f),
        PointSlot(PositionId.HIGH, 0.4f, 0.4f, elevation = 1),
        PointSlot(PositionId.LOW, -0.4f, -0.4f, elevation = -1),
        PointSlot(PositionId.HIGH_LEFT, -0.4f, 0.4f, elevation = 1),
        PointSlot(PositionId.LOW_RIGHT, 0.4f, -0.4f, elevation = -1),
    )

    private val CAR_ALL = listOf(
        PointSlot(PositionId.DRIVER_CENTER, -0.38f, 0.15f, main = true),
        PointSlot(PositionId.DRIVER_LEFT, -0.55f, 0.15f),
        PointSlot(PositionId.DRIVER_RIGHT, -0.21f, 0.15f),
        PointSlot(PositionId.PASSENGER_CENTER, 0.38f, 0.15f, main = true),
        PointSlot(PositionId.PASSENGER_LEFT, 0.21f, 0.15f),
        PointSlot(PositionId.PASSENGER_RIGHT, 0.55f, 0.15f),
    )

    /** Points to measure, in order. In the car, [roomPoints] is ignored (always 6). */
    fun slots(mode: MeasureMode, roomPoints: Int): List<PointSlot> = when (mode) {
        MeasureMode.ROOM -> ROOM_ALL.take(roomPoints.coerceIn(ROOM_MIN_POINTS, ROOM_MAX_POINTS))
        MeasureMode.CAR -> CAR_ALL
        MeasureMode.IMPORT -> emptyList()
    }

    /** Every position of every mode (weights saved by position, D52). */
    fun allSlots(): List<PointSlot> = ROOM_ALL + CAR_ALL

    /** Minimum number of valid points to see the result. */
    fun minValidPoints(mode: MeasureMode): Int = if (mode == MeasureMode.ROOM) 3 else 2

    fun canViewResult(mode: MeasureMode, validCount: Int): Boolean = validCount >= minValidPoints(mode)

    /** Countdown before each measurement sound (s): time to move away or leave the room (tester feedback). */
    const val COUNTDOWN_S = 10
}

/** Advice given after the level check. */
enum class LevelAdvice {
    OK,
    /** Turn the volume up. */
    RAISE,
    /** Turn the volume down. */
    LOWER,
    /** Slight compression, not blocking: the sweep will be played lower. */
    LIMITER_LIGHT,
    /** Compression too strong: lower the volume and start again. */
    LIMITER_REDO,
    INCONCLUSIVE,
}

object LevelGuide {
    const val TOO_QUIET_DBFS = -36.0
    const val TOO_LOUD_DBFS = -12.0
    const val LIGHT_LIMITER_MIN_DELTA_DB = 11.0

    fun advise(verdict: MicVerdict, levelHighDbfs: Double, deltaDb: Double): LevelAdvice = when {
        verdict == MicVerdict.INCONCLUSIVE -> LevelAdvice.INCONCLUSIVE
        verdict == MicVerdict.TOO_QUIET || levelHighDbfs < TOO_QUIET_DBFS -> LevelAdvice.RAISE
        verdict == MicVerdict.CLIPPING || levelHighDbfs > TOO_LOUD_DBFS -> LevelAdvice.LOWER
        verdict == MicVerdict.LIMITER_DETECTED ->
            if (deltaDb >= LIGHT_LIMITER_MIN_DELTA_DB) LevelAdvice.LIMITER_LIGHT else LevelAdvice.LIMITER_REDO
        else -> LevelAdvice.OK
    }

}
