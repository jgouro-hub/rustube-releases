package com.rustube.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WaveTest {
    private val wave = "_Ag".repeat(200)

    @Test
    fun `on lit l'onde et les parties du PC`() {
        val o = Outline.read(wave, "174.0|I0 D250 X300 B600 D700 O900")!!
        assertEquals(200, o.columns)
        assertEquals(listOf(1f, 0f, 32 / 63f), (0..2).map { o.level(199, it) })
        assertEquals(174f, o.bpm)
        assertEquals(listOf("Intro", "Drop", "Break", "Drop", "Outro"), o.parts.map { it.kind.label })
        assertEquals(Part(Part.Kind.DROP, 0.25f, 0.6f), o.parts[1])
        assertEquals(1f, o.parts.last().to)
        assertEquals(0.7f, o.nextDrop(0.25f)!!.from)
        assertEquals(0.25f, o.nextDrop(0.8f)!!.from)
        assertNull(Outline.read(wave)!!.nextDrop(0f))
    }

    @Test
    fun `un fichier abime est ignore ligne par ligne`() {
        assertNull(Outline.read(""))
        assertNull(Outline.read("é".repeat(600)))
        assertTrue(Outline.read(wave, "n'importe quoi|")!!.parts.isEmpty())
        val l = Outline.lines("a|b\t$wave\t128.0|I0\ncoupé\nc|d\tcourt\t\ne|f\t$wave\t\n")
        assertEquals(setOf("a|b", "e|f"), l.keys)
        assertTrue(WaveFile.ours("ondes-${"a1".repeat(8)}.txt") && !WaveFile.ours("ondes-x.txt"))
    }
}
