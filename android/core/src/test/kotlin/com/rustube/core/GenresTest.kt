package com.rustube.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class GenresTest {
    /** Les mêmes attentes que `genres.rs` : PC et téléphone montrent la même couleur. */
    @Test
    fun `colors are the same everywhere`() {
        val got = Genres.places(listOf("Tribe", "bass house", "Dub-HipHop-Triphop", "Été", "Hardtek"))
        assertEquals(listOf("bass house" to 6, "Dub-HipHop-Triphop" to 0, "Hardtek" to 8, "Tribe" to 3, "Été" to 7), got.toList())
        assertEquals(12, Genres.places((0 until 12).map { "g$it" }).values.toSet().size)
        assertEquals(30, Genres.places((0 until 30).map { "g$it" }).size)
    }

    @Test
    fun `a move shows at once and gives way to the disk`() {
        var known: Map<RecKey, Rec> = emptyMap()
        fun add(r: Rec?) { if (r != null) known = known + (r.key to r) }
        val e = Edits("a".repeat(16)) { 1000 }
        val air = Item("Air", "Delta")
        for (t in listOf("Delta", "Autre")) add(Merge.put(null, Kinds.TRACK, Keys.trackKey("Air", t), Fields.of("artist" to "Air", "title" to t), 1, "pc"))
        add(e.setHome(known, "Air", "French"))
        assertEquals("French", Library(known).genreOf(air))
        add(e.move(known, air.key, "Dub"))
        assertNull(e.move(known, air.key, "Dub"))
        var l = Library(known)
        assertEquals("Dub", l.genreOf(air))
        assertEquals(listOf("Autre"), l.elsewhere("AIR", "Dub").map { it.title })
        assertEquals(listOf("Delta"), l.inGenre("Dub").map { it.title })
        // fait par le PC : la demande est close, le disque parle
        add(Merge.remove(known.getValue(RecKey(Kinds.MOVE, air.key)), 2000, "pc"))
        assertEquals("French", Library(known).genreOf(air))
        add(e.moveArtist(known, "Air", "Tribe"))
        l = Library(known)
        assertEquals(listOf("Tribe", "Tribe"), l.tracks.map { l.genreOf(it) })
        assertEquals(0, l.elsewhere("Air", "Tribe").size)
    }
}
