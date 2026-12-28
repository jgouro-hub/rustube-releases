package com.rustube.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FollowTest {
    private fun item(n: Int, video: String = "v$n") = Item("Artiste $n", "Titre $n", video)

    @Test
    fun `follows the radio without repeating the queue`() {
        val queue = listOf(item(1), item(2))
        val radio = listOf(item(2), item(3), item(3), Item("Artiste 1", "Titre 1 (Official Video)", "autre"), item(4, "")) + (5..40).map { item(it) }
        val next = Follow.next(queue, radio, emptyList(), 1)
        assertEquals(Follow.LOT, next.size)
        assertEquals(listOf(3, 5, 6), next.take(3).map { it.title.removePrefix("Titre ").toInt() })
    }

    @Test
    fun `falls back on the user's own tracks`() {
        val own = (1..10).map { item(it, "") }
        val queue = listOf(item(1), item(2), item(3))
        val next = Follow.next(queue, emptyList(), own, 7)
        assertEquals(7, next.size)
        assertTrue(next.none { it.key in queue.map(Item::key) })
        assertEquals(next, Follow.next(queue, emptyList(), own, 7))
        // tout a été joué : on reprend par le plus ancien, sans rejouer la fin de la file
        val all = (1..10).map { item(it) }
        val again = Follow.next(all, emptyList(), own, 7)
        assertEquals((1..5).map { item(it).key }.toSet(), again.map { it.key }.toSet())
        assertTrue(Follow.next(queue, emptyList(), emptyList(), 7).isEmpty())
    }

    @Test
    fun `heard after twenty seconds or half`() {
        assertFalse(Follow.heard(19_000, 180_000))
        assertTrue(Follow.heard(20_000, 180_000))
        assertTrue(Follow.heard(10_000, 20_000))
        assertFalse(Follow.heard(10_000, 0))
    }

    @Test
    fun `finds the same track among search hits`() {
        val hits = listOf(Song("a", "Vinka", "Pathetik (Remix)"), Song("b", "Autre", "Pathetik"), Song("c", "Vinka", "PATHETIK (Official Video)"))
        assertEquals("c", Match.best("Vinka", "Pathetik", hits)!!.id)
        assertEquals("b", Match.best("Inconnu", "Pathetik", hits)!!.id)
        assertEquals("a", Match.best("Inconnu", "Rien", hits)!!.id)
        assertEquals(null, Match.best("Vinka", "Pathetik", emptyList()))
        assertEquals("Vinka Pathetik", Match.query("Vinka", "Pathetik"))
        assertEquals("Pathetik", Match.query("", "Pathetik"))
    }
}
