package com.rustube.net

import com.rustube.core.Song
import com.rustube.core.ytm.Ytm
import java.io.IOException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class YtMusicTest : WebTest() {
    private val music get() = YtMusic(client, base)

    @Test
    fun `cherche des titres`() {
        answer(200, """{"contents":[{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"wU26xVT_vBU"},"flexColumns":[
            {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Été 🎵"}]}}},
            {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Zoé"},{"text":" • "},{"text":"3:28"}]}}}]}}]}""")
        assertEquals(listOf(Song("wU26xVT_vBU", "Zoé", "Été 🎵", "3:28")), music.search("été"))
        val r = server.takeRequest()
        assertEquals("POST", r.method)
        assertEquals("/youtubei/v1/search?alt=json", r.target)
        assertEquals("application/json", r.headers["Content-Type"])
        assertEquals("https://music.youtube.com", r.headers["Origin"])
        assertTrue(r.headers["User-Agent"]!!.startsWith("Mozilla/5.0"))
        assertEquals(Ytm.searchBody("été"), r.body!!.utf8())
    }

    @Test
    fun `demande la radio`() {
        answer(200, """{"a":{"playlistPanelVideoRenderer":{"videoId":"wU26xVT_vBU","title":{"runs":[{"text":"T"}]}}}}""")
        assertEquals(listOf(Song("wU26xVT_vBU", "", "T")), music.radio("wU26xVT_vBU"))
        val r = server.takeRequest()
        assertEquals("/youtubei/v1/next?alt=json", r.target)
        assertEquals(Ytm.radioBody("wU26xVT_vBU"), r.body!!.utf8())
    }

    @Test
    fun `aucun résultat n'est pas une panne`() {
        answer(200, "{}")
        assertEquals(emptyList<Song>(), music.search("x"))
    }

    @Test
    fun `une panne se dit`() {
        answer(403)
        assertEquals("YouTube Music ne répond pas (403).", assertThrows(IOException::class.java) { music.search("x") }.message)
        answer(200, "<html>Avant de continuer</html>")
        assertDown { music.search("x") }
        server.close()
        assertThrows(IOException::class.java) { music.search("x") }
    }
}
