package com.rustube.core

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** La forme d'onde d'un morceau : le volume et la part des basses, par colonne, de 0 à 255. Même calcul que `onde.rs` sur le PC. */
class WaveMaker(private val channels: Int, rate: Int) {
    private val step = max(rate, 1000) / 25 * channels // 40 ms
    private val k = (1 - exp(-2 * PI * 150 / max(rate, 1000))).toFloat() // ne laisse passer que les basses
    private val a = FloatArray(channels)
    private val b = FloatArray(channels)
    private var c = 0
    private var n = 0
    private var all = 0.0
    private var bass = 0.0
    private val steps = ArrayList<FloatArray>()

    /** Un échantillon, de -1 à 1 ; les voix alternent. */
    fun add(s: Float) {
        a[c] += k * (s - a[c])
        b[c] += k * (a[c] - b[c])
        all += s * s
        bass += b[c] * b[c]
        if (++c == channels) c = 0
        if (++n == step) flush()
    }

    private fun flush() {
        steps.add(floatArrayOf(sqrt(all / n).toFloat(), sqrt(bass / n).toFloat()))
        all = 0.0
        bass = 0.0
        n = 0
    }

    /** Volume puis basses de chaque colonne ; vide s'il n'y a pas de son. */
    fun done(columns: Int = COLUMNS): ByteArray {
        if (n > 0) flush()
        if (steps.isEmpty()) return ByteArray(0)
        val levels = steps.map { it[0] }.sorted()
        // un seul pic isolé ne doit pas écraser tout le reste
        val top = levels[(levels.size - 1) * 99 / 100]
        if (top <= 0f) return ByteArray(0)
        val out = ByteArray(columns * 2)
        for (col in 0 until columns) {
            val from = (col.toLong() * steps.size / columns).toInt()
            val to = ((col + 1L) * steps.size / columns).toInt().coerceIn(from + 1, steps.size)
            for (i in 0..1) {
                var sum = 0f
                var high = 0f
                for (x in from until to) { sum += steps[x][i]; high = max(high, steps[x][i]) }
                val level = (sum / (to - from) + high) / 2
                out[col * 2 + i] = ((level / top).coerceIn(0f, 1f).pow(1.5f) * 255).toInt().toByte()
            }
        }
        return out
    }

    companion object {
        const val COLUMNS = 400
    }
}
