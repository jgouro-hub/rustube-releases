package com.rustube.net

import com.rustube.core.CloudDenied
import com.rustube.core.CloudFile
import com.rustube.core.CloudMissing
import java.io.IOException
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class DriveTest : WebTest() {
    /** Donne « t1 », puis « t2 » une fois « t1 » refusé. */
    private class Tokens : TokenSource {
        val refused = ArrayList<String>()
        override fun token() = "t${refused.size + 1}"
        override fun invalidate(token: String) { refused.add(token) }
    }

    private val tokens = Tokens()
    private val drive get() = Drive(client, tokens, base)

    private fun refusal(reason: String) = """{"error":{"errors":[{"domain":"global","reason":"$reason","message":"m"}],"code":403,"message":"m"}}"""

    @Test
    fun `liste toutes les pages`() {
        answer(200, """{"nextPageToken":"a+b/c=&d","files":[{"id":"1","name":"un.json"},{"id":"x"}]}""")
        answer(200, """{"files":[{"id":"2","name":"deux.json"}]}""")
        assertEquals(listOf(CloudFile("1", "un.json"), CloudFile("2", "deux.json")), drive.list())
        val first = server.takeRequest()
        assertEquals("GET", first.method)
        assertEquals("Bearer t1", first.headers["Authorization"])
        assertEquals("/drive/v3/files", first.url.encodedPath)
        assertEquals("appDataFolder", first.url.queryParameter("spaces"))
        assertEquals("1000", first.url.queryParameter("pageSize"))
        assertEquals("nextPageToken,files(id,name,md5Checksum)", first.url.queryParameter("fields"))
        assertNull(first.url.queryParameter("pageToken"))
        assertEquals("a+b/c=&d", server.takeRequest().url.queryParameter("pageToken"))
    }

    @Test
    fun `une liste illisible n'est pas un dossier vide`() {
        for (body in listOf("", "<html>", "{}", "[]")) {
            answer(200, body)
            assertDown { drive.list() }
        }
        answer(200, """{"files":[]}""")
        assertEquals(emptyList<CloudFile>(), drive.list())
    }

    @Test
    fun `lit un fichier`() {
        answer(200, "{\"é\":\"🎵\"}")
        assertEquals("{\"é\":\"🎵\"}", drive.read("a/b"))
        assertEquals("/drive/v3/files/a%2Fb?alt=media", server.takeRequest().target)
    }

    @Test
    fun `crée puis remplit`() {
        answer(200, """{"id":"neuf"}""")
        answer(200, """{"id":"neuf"}""")
        assertEquals("neuf", drive.create("mes \"sons\".json", "{\"é\":1}"))
        val meta = server.takeRequest()
        assertEquals("POST", meta.method)
        assertEquals("/drive/v3/files?fields=id", meta.target)
        assertEquals("application/json", meta.headers["Content-Type"])
        assertEquals(Json.parseToJsonElement("""{"name":"mes \"sons\".json","parents":["appDataFolder"]}"""), Json.parseToJsonElement(meta.body!!.utf8()))
        val content = server.takeRequest()
        assertEquals("PATCH", content.method)
        assertEquals("/upload/drive/v3/files/neuf?uploadType=media", content.target)
        assertEquals("application/json", content.headers["Content-Type"])
        assertEquals("{\"é\":1}", content.body!!.utf8())
    }

    @Test
    fun `remplace le contenu`() {
        answer(200, "{}")
        drive.update("7", "{}")
        assertEquals("PATCH /upload/drive/v3/files/7?uploadType=media HTTP/1.1", server.takeRequest().requestLine)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `un jeton périmé est remplacé une fois`() {
        answer(401)
        answer(200, "{}")
        drive.update("7", "corps")
        assertEquals(listOf("t1"), tokens.refused)
        assertEquals("Bearer t1", server.takeRequest().headers["Authorization"])
        val again = server.takeRequest()
        assertEquals(listOf("Bearer t2"), again.headers.values("Authorization"))
        assertEquals("corps", again.body!!.utf8())
    }

    @Test
    fun `deux refus demandent une reconnexion`() {
        answer(401)
        answer(401)
        assertThrows(CloudDenied::class.java) { drive.read("7") }
        assertEquals(2, server.requestCount)
        assertEquals(listOf("t1", "t2"), tokens.refused)
    }

    @Test
    fun `un accès retiré demande une reconnexion`() {
        for (reason in listOf("insufficientPermissions", "authError")) {
            answer(403, refusal(reason))
            assertThrows(CloudDenied::class.java) { drive.list() }
        }
        answer(403, """{"error":{"code":403,"status":"PERMISSION_DENIED","details":[{"reason":"ACCESS_TOKEN_SCOPE_INSUFFICIENT"}]}}""")
        assertThrows(CloudDenied::class.java) { drive.list() }
    }

    @Test
    fun `une panne passagère ne déconnecte pas`() {
        for (reason in listOf("rateLimitExceeded", "userRateLimitExceeded", "storageQuotaExceeded")) {
            answer(403, refusal(reason))
            assertDown { drive.list() }
        }
        for (code in listOf(400, 403, 429, 500, 503)) {
            answer(code, "secret")
            assertFalse(assertThrows(IOException::class.java) { drive.list() }.message!!.contains("secret"))
        }
        assertEquals(emptyList<String>(), tokens.refused)
    }

    @Test
    fun `un fichier effacé se reconnaît`() {
        answer(404, refusal("notFound"))
        assertThrows(CloudMissing::class.java) { drive.read("7") }
        answer(404, refusal("notFound"))
        assertThrows(CloudMissing::class.java) { drive.update("7", "{}") }
        answer(404)
        assertDown { drive.list() }
    }

    @Test
    fun `l'échec du jeton remonte tel quel`() {
        fun with(e: Exception) = Drive(client, object : TokenSource {
            override fun token() = throw e
            override fun invalidate(token: String) = Unit
        }, base)
        assertThrows(CloudDenied::class.java) { with(CloudDenied()).list() }
        assertDown { with(IOException("hors ligne")).list() }
        assertEquals(0, server.requestCount)
    }
}
