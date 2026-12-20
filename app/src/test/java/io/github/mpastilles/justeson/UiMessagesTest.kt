// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson

import java.util.Locale
import org.junit.Test
import org.junit.Assert.assertEquals

/** Formatage des nombres dans les textes venus du moteur : même rendu qu'avant en français, point décimal en anglais. */
class UiMessagesTest {
    private val fr = Locale.FRANCE
    private val en = Locale.US

    @Test
    fun pointNumbers() {
        assertEquals("−1,5", UiMessages.num(fr, -1.5, 1))
        assertEquals("−1.5", UiMessages.num(en, -1.5, 1))
        assertEquals("1,2 kHz", UiMessages.freq(fr, 1_234.0))
        assertEquals("1.2 kHz", UiMessages.freq(en, 1_234.0))
        assertEquals("850 Hz", UiMessages.freq(en, 850.2))
        assertEquals("?", UiMessages.freq(en, Double.NaN))
    }

    @Test
    fun importNumbers() {
        assertEquals("-3,0", UiMessages.plain(fr, -3.0))
        assertEquals("-3.0", UiMessages.plain(en, -3.0))
        assertEquals("20 Hz", UiMessages.importHz(en, 20.0))
        assertEquals("1.5 kHz", UiMessages.importHz(en, 1_500.0))
    }

    @Test
    fun verificationNumbers() {
        assertEquals("2,5 dB", UiMessages.verifDb(fr, 2.5))
        assertEquals("2.5 dB", UiMessages.verifDb(en, 2.5))
        assertEquals("5 kHz", UiMessages.verifHz(en, 5_000.0))
        assertEquals("100 Hz", UiMessages.verifHz(fr, 100.0))
    }
}
