package com.rustube.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ShelfTest {
    @Test
    fun `la bibliothèque réunit tout une seule fois`() {
        var known: Map<RecKey, Rec> = emptyMap()
        fun add(r: Rec?) { if (r != null) known = known + (r.key to r) }
        val e = Edits("a".repeat(16)) { 1000 }
        fun track(a: String, t: String) = add(Merge.put(null, Kinds.TRACK, Keys.trackKey(a, t), Fields.of("artist" to a, "title" to t, "video" to "v$t", "duration" to 60), 5, "a"))
        track("Vinka", "Pathetik")
        track("O.B.F, Vinka", "Zion")
        add(e.toggleFlame(known, Item("Vinka", "Pathetik")))
        add(e.toggleFlame(known, Item("VINKA", "Autre")))
        val p = e.createPlaylist(known, "Dub"); add(p)
        add(e.addToPlaylist(known, p.id, Item("Panda Dub", "Antilope")))
        val lib = Library(known)
        assertEquals(listOf("Antilope", "Autre", "Pathetik", "Zion"), lib.all.map { it.title })
        assertEquals("1:00", lib.all[2].duration)
        assertEquals(listOf("O.B.F" to 1, "Panda Dub" to 1, "Vinka" to 3), lib.artists.map { it.name to it.tracks.size })
        assertEquals(3, lib.by("vinka").size)
    }

    @Test
    fun `chaque artiste a son genre et le PC recoit les demandes`() {
        var known: Map<RecKey, Rec> = emptyMap()
        fun add(r: Rec?) { if (r != null) known = known + (r.key to r) }
        val e = Edits("b".repeat(16)) { 10 }
        for (g in listOf("Tribe", "bass house")) add(Merge.put(null, Kinds.GENRE, g.lowercase(), Fields.of("name" to g), 1, "a"))
        add(e.setHome(known, "FKY", "Tribe"))
        assertEquals(null, e.setHome(known, "FKY", "Tribe"))
        add(Merge.put(null, Kinds.PLACE, Keys.trackKey("FKY", "Ailleurs"), Fields.of("dir" to "bass house/x"), 1, "a"))
        val it = Item("FKY, Vinka", "Zone", "dQw4w9WgXcQ")
        add(e.wish(known, it, ""))
        assertEquals(null, e.wish(known, it, ""))
        // tout FKY : ses duos restent dans son dossier
        add(e.wish(known, it, "", "FKY"))
        assertEquals("FKY", known.getValue(RecKey(Kinds.WISH, it.key)).text("of"))
        val l = Library(known)
        assertEquals(listOf("bass house", "Tribe"), l.genres)
        assertEquals(listOf("Tribe", "bass house", ""), listOf(l.genreOf(it), l.genreOf(Item("FKY", "Ailleurs")), l.genreOf(Item("Habstrakt", "x"))))
        assertEquals(true to false, l.isWished(it) to l.isHad(it))
        add(e.unwish(known, it.key))
        assertEquals(0, Library(known).wishes.size)
        assertEquals("tribe/dub", e.createPlaylist(known, "Dub", "Tribe").id)
    }
}
