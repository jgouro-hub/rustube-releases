package com.rustube.app

import com.rustube.app.play.Ear
import com.rustube.core.Outline
import com.rustube.core.Part
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Le pont entre Kotlin et le moteur : un morceau fabriqué, donné par petits paquets comme le fait le décodeur. */
class EarTest {
    @Test
    fun `le moteur trouve l'onde et les parties`() {
        val where = System.getProperty("java.library.path").orEmpty().split(File.pathSeparator)
        assumeTrue("moteur absent de $where", where.any { File(it, "librustube_moteur.so").isFile })
        val rate = 44_100
        val beat = 60.0 / 128
        val random = java.util.Random(7)
        // mesures, grosse caisse, basse, nappe
        val song = listOf(Triple(16, true, false), Triple(32, true, true), Triple(16, false, false), Triple(32, true, true), Triple(16, true, false))
        val total = song.sumOf { it.first } * 4 * beat
        val buf = ByteBuffer.allocateDirect(8 + 4096).order(ByteOrder.nativeOrder())
        Ear(2, rate).use { ear ->
            var n = 0
            var start = 0.0
            for ((bars, kick, bass) in song) {
                val end = start + bars * 4 * beat
                while (n / rate.toDouble() < end) {
                    buf.position(8)
                    repeat(1024) {
                        val t = n++ / rate.toDouble()
                        val f = t / beat % 1.0 * beat
                        val half = t / beat * 2 % 1.0 * beat / 2
                        var s = 0.12 * (random.nextDouble() * 2 - 1) * exp(-half * 60)
                        if (kick) s += 0.6 * sin(2 * PI * 55 * f) * exp(-f * 14)
                        if (bass) s += 0.3 * sin(2 * PI * 80 * t) else if (!kick) s += 0.1 * sin(2 * PI * 440 * t)
                        val v = (s * 32000).toInt().coerceIn(-32768, 32767).toShort()
                        buf.putShort(v).putShort(v)
                    }
                    ear.hear(buf, 8, 4096)
                    // hors du tampon : refusé, sans planter
                    ear.hear(buf, 8, 100_000)
                }
                start = end
                val o = Outline.read(ear.soFar(total.toFloat()))!!
                val at = (start / total * 200).toInt()
                assertTrue(o.level(at - 3, 0) > 0.05f)
                if (at < 195) assertEquals(0f, o.level(at + 3, 0))
            }
            val (wave, parts) = ear.done()
            val o = Outline.read(wave, parts)!!
            assertEquals(128f, o.bpm, 0.3f)
            assertEquals(Part.Kind.INTRO, o.parts.first().kind)
            assertTrue(parts, o.parts.any { it.kind == Part.Kind.DROP })
        }
    }
}
