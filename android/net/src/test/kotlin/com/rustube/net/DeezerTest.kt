package com.rustube.net

import com.rustube.core.Neighbor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DeezerTest : WebTest() {
    private val deezer get() = Deezer(client, base)

    @Test
    fun `n'accepte qu'un nom identique`() {
        val body = """{"data":[{"id":1,"name":"AC/DC Tribute"},{"id":2,"name":"ac dc","nb_fan":9,"picture_medium":"p"}]}"""
        answer(200, body)
        assertEquals(Neighbor("ac dc", 2, 9, "p"), deezer.find("AC/DC"))
        val url = server.takeRequest().url
        assertEquals("/search/artist", url.encodedPath)
        assertEquals("AC/DC", url.queryParameter("q"))
        assertEquals("5", url.queryParameter("limit"))
        answer(200, body)
        assertNull(deezer.find("AC"))
    }

    @Test
    fun `un nom avec des signes spéciaux arrive entier`() {
        answer(200, """{"data":[]}""")
        assertNull(deezer.find("Simon & Garfunkel + été #1?"))
        assertEquals("Simon & Garfunkel + été #1?", server.takeRequest().url.queryParameter("q"))
    }

    @Test
    fun `les artistes proches`() {
        answer(200, """{"data":[{"id":5,"name":"Justice"},{"id":6,"name":"Cassius"}],"total":2}""")
        assertEquals(listOf("Justice", "Cassius"), deezer.related(27).map { it.name })
        assertEquals("/artist/27/related?limit=20", server.takeRequest().target)
    }

    @Test
    fun `trop de demandes n'est pas « aucun artiste »`() {
        answer(200, """{"error":{"type":"Exception","message":"Quota limit exceeded","code":4}}""")
        assertDown { deezer.related(27) }
        answer(200, """{"error":{"type":"Exception","message":"Quota limit exceeded","code":4}}""")
        assertDown { deezer.find("Justice") }
        answer(500)
        assertDown { deezer.related(27) }
        answer(200, "<html>")
        assertDown { deezer.related(27) }
    }
}
