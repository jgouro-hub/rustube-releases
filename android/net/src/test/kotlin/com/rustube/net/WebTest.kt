package com.rustube.net

import java.io.IOException
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach

/** Un faux serveur, neuf à chaque essai. */
abstract class WebTest {
    protected val server = MockWebServer()
    protected val client = OkHttpClient()
    protected val base get() = server.url("/").toString().trimEnd('/')

    @BeforeEach
    fun open() = server.start()

    @AfterEach
    fun close() = server.close()

    protected fun answer(code: Int, body: String = "") = server.enqueue(MockResponse(code = code, body = body))

    /** La panne exacte : ni un accès refusé, ni une classe dérivée. */
    protected fun assertDown(call: () -> Unit) {
        assertEquals(IOException::class.java, assertThrows(IOException::class.java) { call() }.javaClass)
    }
}
