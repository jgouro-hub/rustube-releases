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
}
