// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.mpastilles.justeson.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** FFT complexe radix-2, en place, sans dépendance externe. */
object Fft {

    fun nextPowerOfTwo(n: Int): Int {
        require(n in 1..(1 shl 30)) { "taille hors limites : $n" }
        var p = 1
        while (p < n) p = p shl 1
        return p
    }

    /**
     * Transforme [re] et [im] en place. La taille doit être une puissance de 2.
     * La transformée inverse est normalisée par 1/n.
     */
    fun transform(re: DoubleArray, im: DoubleArray, inverse: Boolean = false) {
        val n = re.size
        require(n == im.size) { "re et im doivent avoir la même taille" }
        require(n > 0 && (n and (n - 1)) == 0) { "la taille doit être une puissance de 2 : $n" }
        if (n == 1) return

        // Permutation par inversion des bits.
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }

        // Table de facteurs de rotation, calculée une fois pour la précision.
        val half = n / 2
        val cosTable = DoubleArray(half) { cos(2.0 * PI * it / n) }
        val sign = if (inverse) 1.0 else -1.0
        val sinTable = DoubleArray(half) { sign * sin(2.0 * PI * it / n) }

        var len = 2
        while (len <= n) {
            val halfLen = len / 2
            val step = n / len
            var start = 0
            while (start < n) {
                var k = 0
                for (m in 0 until halfLen) {
                    val a = start + m
                    val b = a + halfLen
                    val wr = cosTable[k]
                    val wi = sinTable[k]
                    val tr = re[b] * wr - im[b] * wi
                    val ti = re[b] * wi + im[b] * wr
                    re[b] = re[a] - tr
                    im[b] = im[a] - ti
                    re[a] += tr
                    im[a] += ti
                    k += step
                }
                start += len
            }
            len = len shl 1
        }

        if (inverse) {
            val inv = 1.0 / n
            for (i in 0 until n) {
                re[i] *= inv
                im[i] *= inv
            }
        }
    }
}
