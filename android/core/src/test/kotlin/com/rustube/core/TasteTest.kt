package com.rustube.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TasteTest {
    @Test
    fun `un extrait commence juste avant le drop`() {
        assertEquals(92_000, Taste.start(200_000, 0.5f))
        assertEquals(0, Taste.start(200_000, 0.01f))
        assertEquals(170_000, Taste.start(200_000, 0.99f))
        assertEquals(80_000, Taste.start(240_000, null))
        assertEquals(0, Taste.start(40_000, 0.5f))
        assertEquals(0, Taste.start(0, null))
        assertTrue(Taste.volume(92_000, 92_000, 122_000, true) < 0.2f)
        assertEquals(1f, Taste.volume(100_000, 92_000, 122_000, true))
        assertEquals(0f, Taste.volume(122_000, 92_000, 122_000, true))
        assertEquals(1f, Taste.volume(130_000, 92_000, 122_000, false))
    }

    @Test
    fun `les derniers joues se relisent, une fois chacun`() {
        val a = Item("Vinka", "Pathetik", "wU26xVT_vBU", "3:42")
        val b = Item("", "Sans\tartiste")
        val l = Recents.push(Recents.push(Recents.push(emptyList(), a, Item::key), b, Item::key), a, Item::key)
        assertEquals(listOf(a, Item("", "Sans artiste")), Recents.read(Recents.write(l)))
        assertEquals(emptyList<Item>(), Recents.read("n'importe quoi"))
        assertEquals(Recents.MOST, (0..90).fold(emptyList<Int>()) { x, n -> Recents.push(x, n, Int::toString) }.size)
        fun p(id: String, at: Long, n: Int = 1) = Playlist(id, id, "", List(n) { a }, at)
        assertEquals(listOf("b", "c", "a"), Recents.lists(listOf(p("a", 1), p("b", 2), p("c", 5), p("vide", 9, 0)), mapOf("b" to 7L)).map { it.id })
    }
}
