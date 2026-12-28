package com.rustube.core.ytm

import com.rustube.core.Neighbor
import com.rustube.core.Song
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class YtmTest {
    private fun sample(name: String) = checkNotNull(javaClass.getResource("/ytm/$name")).readText()

    private val garbage = listOf("", "   ", "null", "[]", "3", "\"x\"", "{", "<!DOCTYPE html><html><body>Avant d'accéder à YouTube</body></html>", "{\"error\":{\"code\":403}}", "[".repeat(50_000), "{\"a\":".repeat(5_000) + "1" + "}".repeat(5_000))

    @Test
    fun `une vraie recherche`() {
        val l = Ytm.parseSongs(sample("recherche.json"))
        assertEquals(20, l.size)
        assertEquals(Song("wU26xVT_vBU", "Daft Punk", "One More Time (Radio Edit)", "5:21"), l[0])
        assertEquals(Song("4D7u5KF7SP8", "Daft Punk, Pharrell Williams et Nile Rodgers", "Get Lucky (feat. Pharrell Williams and Nile Rodgers)", "6:10"), l[8])
        assertTrue(l.all { Ytm.validVideoId(it.id) && it.artist.isNotEmpty() && it.duration.isNotEmpty() })
    }

    @Test
    fun `une vraie radio`() {
        val l = Ytm.parseRadio(sample("radio.json"))
        assertEquals(50, l.size)
        assertEquals(Song("wU26xVT_vBU", "Daft Punk", "One More Time (Radio Edit)", "5:21"), l[0])
        assertEquals("Daft Punk, Pharrell Williams et Nile Rodgers", l[12].artist)
        assertEquals(Song("3Ngzk9h247I", "Oliver Cheatham", "Get Down Saturday Night (Special Extended Version)", "7:35"), l[49])
    }

    @Test
    fun `les cas tordus d'une recherche`() {
        assertEquals(
            listOf(
                Song("aaaaaaaaaaa", "Björk", "Jóga « live » 🎵", "1:02:03"),
                Song("bbbbbbbbbbb", "東京事変", "群青日和"),
                Song("ccccccccccc", "", "Sans artiste"),
            ),
            Ytm.parseSongs(sample("recherche-cas.json")),
        )
    }

    @Test
    fun `les cas tordus d'une radio`() {
        assertEquals(
            listOf(
                Song("aaaaaaaaaaa", "Simon & Garfunkel", "Cecilia", "2:55"),
                Song("bbbbbbbbbbb", "A & B, C", "Version son", "1:02:03"),
                Song("ddddddddddd", "", "Ni artiste ni durée"),
            ),
            Ytm.parseRadio(sample("radio-cas.json")),
        )
    }

    @Test
    fun `une réponse illisible donne une liste vide`() {
        for (g in garbage) {
            assertEquals(emptyList<Song>(), Ytm.parseSongs(g))
            assertEquals(emptyList<Song>(), Ytm.parseRadio(g))
            assertEquals(emptyList<Neighbor>(), DeezerParse.artists(g))
        }
    }

    @Test
    fun `les demandes sont bien échappées`() {
        val q = "l'\"été\" \\ \n 🎵"
        val s = Json.parseToJsonElement(Ytm.searchBody(q))
        assertEquals(q, s["query"].str())
        assertEquals("EgWKAQIIAWoMEA4QChADEAQQCRAF", s["params"].str())
        assertEquals("WEB_REMIX", s["context"]["client"]["clientName"].str())
        assertEquals("1.20240101.01.00", s["context"]["client"]["clientVersion"].str())
        assertEquals("fr", s["context"]["client"]["hl"].str())
        val r = Json.parseToJsonElement(Ytm.radioBody("wU26xVT_vBU", "en"))
        assertEquals("wU26xVT_vBU", r["videoId"].str())
        assertEquals("RDAMVMwU26xVT_vBU", r["playlistId"].str())
        assertEquals("true", r["isAudioOnly"].toString())
        assertEquals("en", r["context"]["client"]["hl"].str())
    }

    @Test
    fun `les identifiants de vidéo`() {
        assertTrue(Ytm.validVideoId("wU26xVT_vB-"))
        for (bad in listOf("", "wU26xVT_vB", "wU26xVT_vBUx", "wU26xVT vBU", "wU26xVT/vBU", "wU26xVTévBU", "wU26xVT_vBU\n")) assertFalse(Ytm.validVideoId(bad), bad)
    }

    @Test
    fun `les artistes de Deezer`() {
        val json = """{"data":[
            {"id":27,"name":"Daft Punk","nb_fan":4500000,"picture_medium":"https://x/250.jpg","type":"artist"},
            {"id":28,"name":"Sans photo"},
            {"name":"Sans numéro"},{"id":29},{"id":"30","name":"Numéro en texte"},{"id":31,"name":5},null,7],"total":3}"""
        assertEquals(listOf(Neighbor("Daft Punk", 27, 4500000, "https://x/250.jpg"), Neighbor("Sans photo", 28)), DeezerParse.artists(json))
    }
}
