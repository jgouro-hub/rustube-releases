package com.rustube.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.sin

class WaveTest {
    private fun WaveMaker.tone(hz: Double, amp: Double, secs: Int) =
        repeat(48_000 * secs) { i -> val s = (amp * sin(2 * PI * hz * i / 48_000)).toFloat(); add(s); add(s) }

    @Test
    fun `on voit le break et le drop`() {
        val w = WaveMaker(2, 48_000)
        w.tone(1000.0, 0.2, 10)
        w.tone(60.0, 0.9, 10)
        val o = w.done(100)
        fun v(col: Int, i: Int) = o[col * 2 + i].toInt() and 0xff
        assertEquals(200, o.size)
        assertTrue(v(75, 0) > 3 * v(25, 0))
        assertTrue(v(75, 1) > 100 && v(25, 1) < 10)
    }

    @Test
    fun `le silence n'a pas d'onde`() {
        assertEquals(0, WaveMaker(2, 48_000).done().size)
        val w = WaveMaker(1, 8_000)
        repeat(8_000) { w.add(0f) }
        assertEquals(0, w.done().size)
        w.add(1f)
        // très court : chaque colonne a quand même une valeur
        assertEquals(800, WaveMaker(1, 8_000).apply { repeat(500) { add(0.5f) } }.done().size)
    }
}
