// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.flow

import io.github.mpastilles.justeson.correction.Correction
import io.github.mpastilles.justeson.correction.CorrectionCodec
import io.github.mpastilles.justeson.dsp.EqProfile
import io.github.mpastilles.justeson.measure.MeasureMode
import io.github.mpastilles.justeson.measure.TargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Weights of the points (D52): fixed by default, saved with the profile, taken back by the verification. */
class PointWeightsTest {
    private val room = MeasurePlan.slots(MeasureMode.ROOM, 7)

    @Test fun `poids par defaut, 2 pour la place principale`() {
        val w = PointWeights.of(room.map { PointEntry(it) })
        assertEquals(2.0, w.getValue("CENTER"), 0.0)
        assertEquals(1.0, w.getValue("LEFT"), 0.0)
        assertTrue(PointWeights.allDefault(w))
        assertFalse(PointWeights.allDefault(w + ("LEFT" to 0.5)))
    }

    @Test fun `aller-retour du texte et refus d'un contenu illisible`() {
        val w = linkedMapOf("CENTER" to 1.0, "LEFT" to 0.5, "DRIVER_CENTER" to 2.0)
        assertEquals(w, PointWeights.decode(PointWeights.encode(w)))
        assertNull(PointWeights.decode("CENTER:abc"))
        assertNull(PointWeights.decode("NOWHERE:1.0"))
        assertNull(PointWeights.decode("CENTER:-1"))
        assertNull(PointWeights.decode(""))
    }

    @Test fun `la verification reprend les poids enregistres, sinon les poids par defaut`() {
        val saved = mapOf("CENTER" to 1.0, "LEFT" to 2.0)
        val w = PointWeights.restore(room, saved)
        assertEquals(1.0, w[0], 0.0)
        assertEquals(2.0, w[1], 0.0)
        assertEquals(1.0, w[2], 0.0)
        assertEquals(room.map { it.defaultWeight }, PointWeights.restore(room, null))
    }

    @Test fun `les poids font l'aller-retour du profil, un ancien profil se relit sans`() {
        val c = Correction(
            profile = EqProfile(0.0, emptyList()), target = TargetKind.ROOM, mode = MeasureMode.ROOM,
            freqsHz = doubleArrayOf(20.0, 1000.0), measuredDb = DoubleArray(2), targetDb = DoubleArray(2),
            correctionLowHz = 40.0, correctionHighHz = 5_000.0, rmsErrorBeforeDb = 1.0, outputName = null, createdAtMs = 0L,
            pointWeights = mapOf("CENTER" to 1.0, "LEFT" to 0.5),
        )
        assertEquals(c.pointWeights, CorrectionCodec.decode(CorrectionCodec.encode(c))!!.pointWeights)
        assertNull(CorrectionCodec.decode(CorrectionCodec.encode(c.copy(pointWeights = null)))!!.pointWeights)
    }
}
