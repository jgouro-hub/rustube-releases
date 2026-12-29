package com.rustube.core.ytm

import com.rustube.core.Neighbor
import com.rustube.core.Release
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
        assertEquals(Song("4D7u5KF7SP8", "Daft Punk, Pharrell Williams, Nile Rodgers", "Get Lucky (feat. Pharrell Williams and Nile Rodgers)", "6:10"), l[8])
        assertTrue(l.all { Ytm.validVideoId(it.id) && it.artist.isNotEmpty() && it.duration.isNotEmpty() })
    }

    @Test
    fun `une vraie radio`() {
        val l = Ytm.parseRadio(sample("radio.json"))
        assertEquals(50, l.size)
        assertEquals(Song("wU26xVT_vBU", "Daft Punk", "One More Time (Radio Edit)", "5:21"), l[0])
        assertEquals("Daft Punk, Pharrell Williams, Nile Rodgers", l[12].artist)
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
                Song("bbbbbbbbbbb", "A, B, C", "Version son", "1:02:03"),
                Song("ddddddddddd", "", "Ni artiste ni durée"),
            ),
            Ytm.parseRadio(sample("radio-cas.json")),
        )
    }

    @Test
    fun `les sorties d'un artiste`() {
        fun card(id: String, title: String, about: String) = """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"$title"}]},"subtitle":{"runs":[$about]},"navigationEndpoint":{"browseEndpoint":{"browseId":"$id"}},
            "thumbnailRenderer":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"https://x/petit"},{"url":"https://x/grand"}]}}}}}"""
        fun shelf(title: String, more: String, cards: String) = """{"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"$title"}]}$more}},"contents":[$cards]}}"""
        val page = "[" + listOf(
            shelf("Albums", "", card("MPREb_a", "Horizons", """{"text":"2019"}""")),
            shelf("Singles et EP", ""","moreContentButton":{"buttonRenderer":{"navigationEndpoint":{"browseEndpoint":{"browseId":"MPADx","params":"P%3D"}}}}""", card("MPREb_b", "Lent", """{"text":"EP"},{"text":" • "},{"text":"2018"}""")),
            shelf("Vous aimerez peut-être aussi", "", card("UCx", "THK", "")),
        ).joinToString(",") + "]"
        val (l, more) = Ytm.parseReleases(page)
        assertEquals(listOf(Release("MPREb_a", "Horizons", "2019", "https://x/grand", true), Release("MPREb_b", "Lent", "EP, 2018", "https://x/grand", false)), l)
        assertEquals(listOf(Ytm.More("MPADx", "P%3D", false)), more)
    }

    @Test
    fun `la page d'un album donne la durée à part, et l'artiste par son nom exact`() {
        fun text(t: String) = """{"text":{"runs":[{"text":"$t"}]}}"""
        val row = """[{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"uo6q8FmN2qs"},"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":${text("Waves")}},{"musicResponsiveListItemFlexColumnRenderer":{"text":{}}}],"fixedColumns":[{"musicResponsiveListItemFixedColumnRenderer":${text("2:38")}}]}}]"""
        assertEquals(listOf(Song("uo6q8FmN2qs", "", "Waves", "2:38")), Ytm.parseSongs(row))
        fun artist(id: String, name: String) = """{"musicResponsiveListItemRenderer":{"navigationEndpoint":{"browseEndpoint":{"browseId":"$id"}},"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":${text(name)}}]}}"""
        val found = "[${artist("UCa", "Panda")},${artist("UCb", "Panda Dub")}]"
        assertEquals("UCb", Ytm.parseArtist(found, "panda dub"))
        assertEquals(null, Ytm.parseArtist(found, "Vinka"))
    }

    @Test
    fun `tous les titres d'un artiste, page après page`() {
        val row = """{"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"uo6q8FmN2qs"},"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Waves"}]}}}]}}"""
        val page = """{"a":[{"musicShelfRenderer":{"bottomEndpoint":{"browseEndpoint":{"browseId":"VLOLAK5uy_abc"}},"contents":[$row]}},{"musicCarouselShelfRenderer":{}}]}"""
        assertEquals("VLOLAK5uy_abc", Ytm.parseAllSongs(page))
        assertEquals(listOf("Waves"), Ytm.parseTopSongs(page).map { it.title })
        assertEquals("suite", Ytm.parseNext("""{"c":[$row,{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"suite"}}}}]}"""))
        assertEquals(null, Ytm.parseNext(page))
        assertEquals("suite", Json.parseToJsonElement(Ytm.nextBody("suite"))["continuation"].str())
    }

    @Test
    fun `une réponse illisible donne une liste vide`() {
        for (g in garbage) {
            assertEquals(emptyList<Release>() to emptyList<Ytm.More>(), Ytm.parseReleases(g))
            assertEquals(null, Ytm.parseArtist(g, "x"))
            assertEquals(null, Ytm.parseAllSongs(g))
            assertEquals(null, Ytm.parseNext(g))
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
