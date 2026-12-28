package com.rustube.net

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException

class UpdatesTest : WebTest() {
    // sha256("abc")
    private val sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val root get() = server.url("/").toString()
    private val updates get() = Updates(client, root)
    private fun told(code: Int, url: String = root + "1234/Rustube-android.apk", sum: String = sha) =
        """{"code":$code,"name":"0.3.0","url":"$url","size":3,"sha256":"$sum"}"""

    @Test
    fun `seule une version plus récente est proposée`() {
        answer(200, told(3))
        assertEquals("0.3.0", updates.check(2)?.name)
        assertEquals("/apk/android.json", server.takeRequest().url.encodedPath)
        answer(200, told(3))
        assertNull(updates.check(3))
        answer(200, told(3))
        assertNull(updates.check(4))
    }

    @Test
    fun `une réponse douteuse est refusée`() {
        for (body in listOf("<html>", "{}", told(3, url = "https://ailleurs.example/a.apk"), told(3, sum = "abc"))) {
            answer(200, body)
            assertThrows<IOException> { updates.check(1) }
        }
        answer(404)
        assertThrows<IOException> { updates.check(1) }
    }

    @Test
    fun `un fichier abîmé ne reste pas`(@TempDir dir: File) {
        answer(200, told(3))
        val v = updates.check(1)!!
        val to = File(dir, "maj.apk")
        answer(200, "abc")
        updates.download(v, to) { }
        assertEquals("abc", to.readText())
        for (bad in listOf("abd", "ab", "abcd")) {
            answer(200, bad)
            assertThrows<IOException> { updates.download(v, to) { } }
            assertFalse(to.exists())
        }
    }
}
