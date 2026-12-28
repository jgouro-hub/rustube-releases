package com.rustube.app

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.rustube.app.play.PlayState
import com.rustube.app.play.PlayerLink
import com.rustube.app.ui.*
import com.rustube.core.*
import kotlinx.coroutines.MainScope
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Chaque écran s'affiche sans erreur ; l'image va dans `app/build/ecrans`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xhdpi")
class ScreensTest {
    @get:Rule val rule = createComposeRule()

    private fun library(): Library {
        var known: Map<RecKey, Rec> = emptyMap()
        fun add(r: Rec?) { if (r != null) known = known + (r.key to r) }
        var now = System.currentTimeMillis()
        val e = Edits("a".repeat(16)) { now++ }
        val l = listOf("Vinka" to "Pathetik", "O.B.F, Charlie P" to "Sixteen Tons Of Pressure", "Panda Dub" to "Antilope", "Kiretek" to "Un titre vraiment très long qui ne tient pas sur une ligne", "Stand High Patrol" to "Boat People", "Vinka" to "Zone")
        for ((a, t) in l) add(Merge.put(null, Kinds.TRACK, Keys.trackKey(a, t), Fields.of("artist" to a, "title" to t, "video" to "dQw4w9WgXcQ", "duration" to 222), now++, "a"))
        add(e.toggleFlame(known, Item("Vinka", "Pathetik")))
        for (n in listOf("Dub", "Tribe", "Pour la route", "Matin calme")) add(e.createPlaylist(known, n))
        add(e.addToPlaylist(known, "dub", Item("Panda Dub", "Antilope")))
        return Library(known)
    }

    @Test
    fun screens() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val lib = library()
        val g = context.graph
        val link = PlayerLink(context, g.locator)
        val env = Env(g, link, mutableStateListOf(Screen.Shelf), MainScope(), SearchMemory(), ShelfMemory(), {}, {}, {})
        val play = PlayState(lib.all, 0, playing = false)
        var shown by mutableStateOf<@Composable () -> Unit>({})
        rule.setContent { RustubeTheme { Column(Modifier.fillMaxSize().background(Crypt)) { shown() } } }
        fun shot(name: String, tabs: Boolean = true, what: @Composable () -> Unit) {
            shown = {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) { what() }
                    if (tabs) { MiniPlayer(env, lib, play); Tabs(env) }
                }
            }
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            repeat(4) { rule.mainClock.advanceTimeBy(500); Thread.sleep(300) }
            val out = File("build/ecrans").apply { mkdirs() }
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, File(out, "$name.png").outputStream())
        }
        rule.mainClock.autoAdvance = false
        shot("accueil") { HomeScreen(env, lib, play) }
        shot("biblio") { ShelfScreen(env, lib, play) }
        shot("artistes") { env.shelf.view = 1; ShelfScreen(env, lib, play) }
        shot("playlists") { PlaylistsScreen(env, lib) }
        env.stack.add(Screen.Player)
        shot("fiche") { CardScreen(env, lib, play, lib.all[1]) }
        shot("lecture", tabs = false) { PlayerScreen(env, lib, play) }
        shot("selecta", tabs = false) { SelectaScreen(env, lib, play) }
        val wave = ByteArray(800) { i -> (if (i % 2 == 0) 90 + (i * 7 % 150) else i * 5 % 120).toByte() }
        shot("plein", tabs = false) { FullScreen(env, lib, play) }
        shot("onde", tabs = false) { Column { Wave(wave, 0.4f, Modifier.fillMaxWidth().height(72.dp)) } }
        val all = listOf("accueil", "biblio", "artistes", "playlists", "fiche", "lecture", "selecta", "plein", "onde").map { android.graphics.BitmapFactory.decodeFile("build/ecrans/$it.png") }
        val (w, h) = all[0].width / 2 to all[0].height / 2
        val sheet = Bitmap.createBitmap(w * 5 + 40, h * 2 + 10, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(sheet)
        c.drawColor(android.graphics.Color.WHITE)
        all.forEachIndexed { i, b -> c.drawBitmap(Bitmap.createScaledBitmap(b, w, h, true), (i % 5 * (w + 10)).toFloat(), (i / 5 * (h + 10)).toFloat(), null) }
        sheet.compress(Bitmap.CompressFormat.PNG, 90, File("build/ecrans/planche.png").outputStream())
    }
}
