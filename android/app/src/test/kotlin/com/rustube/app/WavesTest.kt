package com.rustube.app

import androidx.test.core.app.ApplicationProvider
import com.rustube.app.play.Waves
import com.rustube.core.Item
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WavesTest {
    /** Une longue liste demande toutes ses ondes d'un coup : aucune ne se perd. */
    @Test
    fun `no wave is lost when a whole list asks`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val w = Waves(app, app.graph.locator, OkHttpClient(), CoroutineScope(SupervisorJob() + Dispatchers.Default))
        val list = (1..400).map { Item("Artiste $it", "Titre $it") }
        runBlocking { w.receive("ondes-${"b".repeat(16)}.txt", list.joinToString("\n") { "${it.key}\t${"eee".repeat(200)}\t" }) }
        list.forEach { w.look(it) }
        Thread.sleep(3000)
        assertEquals(400, w.known.value.size)
    }
}
