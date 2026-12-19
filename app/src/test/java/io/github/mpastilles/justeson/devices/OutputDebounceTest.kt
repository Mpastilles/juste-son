// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.devices

import org.junit.Assert.assertEquals
import org.junit.Test

/** Anti-rebond des sorties (retour d'essai : clic au passage par le haut-parleur entre deux appareils Bluetooth). */
class OutputDebounceTest {
    private val bose = CurrentOutput(DeviceKey(OutputKind.BLUETOOTH, "AA:BB:CC:DD:EE:01"), "Bose", 44_100)
    private val sony = CurrentOutput(DeviceKey(OutputKind.BLUETOOTH, "AA:BB:CC:DD:EE:02"), "WF-1000XM5", 48_000)
    private val speaker = CurrentOutput(DeviceKey(OutputKind.BUILTIN_SPEAKER, "builtin"), "Haut-parleur", 48_000)
    private val wired = CurrentOutput(DeviceKey(OutputKind.WIRED, "wired"), "Filaire", 48_000)
    private val usb = CurrentOutput(DeviceKey(OutputKind.USB, "usb"), "DAC", 48_000)
    private val wait = OutputDebounce.INTERNAL_STABLE_MS

    @Test fun `haut-parleur apres Bluetooth attend 600 ms de stabilite`() {
        assertEquals(wait, OutputDebounce.remainingMs(bose, speaker, 1_000, 1_000))
        assertEquals(wait - 350, OutputDebounce.remainingMs(bose, speaker, 1_000, 1_350))
        assertEquals(0L, OutputDebounce.remainingMs(bose, speaker, 1_000, 1_000 + wait))
        assertEquals(0L, OutputDebounce.remainingMs(bose, speaker, 1_000, 5_000))
        // Filaire ou plus aucune sortie : même attente.
        assertEquals(wait, OutputDebounce.remainingMs(bose, wired, 0, 0))
        assertEquals(wait, OutputDebounce.remainingMs(bose, null, 0, 0))
    }

    @Test fun `appareil Bluetooth ou USB annonce tout de suite`() {
        assertEquals(0L, OutputDebounce.remainingMs(bose, sony, 0, 0))
        assertEquals(0L, OutputDebounce.remainingMs(bose, bose.copy(sampleRateHz = 48_000), 0, 0))
        assertEquals(0L, OutputDebounce.remainingMs(bose, usb, 0, 0))
        assertEquals(0L, OutputDebounce.remainingMs(speaker, sony, 0, 0))
    }

    @Test fun `sans Bluetooth annonce pas d'attente`() {
        assertEquals(0L, OutputDebounce.remainingMs(speaker, wired, 0, 0))
        assertEquals(0L, OutputDebounce.remainingMs(wired, speaker, 0, 0))
        assertEquals(0L, OutputDebounce.remainingMs(null, speaker, 0, 0))
    }

    /** Scénario du journal : Bose retirée, 350 ms sur le haut-parleur, puis Sony : une seule bascule, vers Sony. */
    @Test fun `passage bref par le haut-parleur ignore`() {
        val reads = listOf(0L to speaker, 150L to speaker, 352L to sony, 400L to sony, 800L to sony)
        var announced: CurrentOutput? = bose
        var pending: CurrentOutput? = null
        var since = 0L
        val switches = ArrayList<CurrentOutput?>()
        for ((t, out) in reads) {
            if (out == announced) { pending = null; continue }
            if (pending?.key != out.key) { pending = out; since = t }
            if (OutputDebounce.remainingMs(announced, out, since, t) == 0L) { announced = out; pending = null; switches += out }
        }
        assertEquals(listOf<CurrentOutput?>(sony), switches)
    }
}
