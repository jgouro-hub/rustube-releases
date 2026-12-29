package com.rustube.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RetryTest {
    private fun all(why: StreamFail, more: Boolean = true, skipped: Int = 0): List<Retry> {
        val l = ArrayList<Retry>()
        do l.add(Retry.next(why, l.size, skipped, more)) while (l.last() is Retry.Again)
        return l
    }

    @Test
    fun `une mauvaise réponse est redemandée, puis on passe`() {
        assertEquals(listOf(Retry.Again(500), Retry.Again(3_000), Retry.Again(8_000), Retry.Skip), all(StreamFail.FLAKY))
        assertEquals(Retry.Stop, all(StreamFail.FLAKY, more = false).last())
        assertEquals(Retry.Stop, all(StreamFail.FLAKY, skipped = 3).last())
    }

    @Test
    fun `sans réseau on attend plus longtemps, sans passer`() {
        assertEquals(6, all(StreamFail.OFFLINE).size)
        assertEquals(Retry.Stop, all(StreamFail.OFFLINE).last())
    }

    @Test
    fun `un titre retiré est passé, un refus de l'appareil arrête tout`() {
        assertEquals(listOf(Retry.Skip), all(StreamFail.GONE))
        assertEquals(listOf(Retry.Stop), all(StreamFail.BLOCKED))
    }
}
