package com.rustube.app

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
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
private val DUB = com.rustube.core.Keys.playlistId("Dub-HipHop-Triphop", "Dub")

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
        for ((n, g) in listOf("Dub" to "Dub-HipHop-Triphop", "Tribe" to "Tribe", "Teuf 2026" to "Tribe", "Matin calme" to "", "Steppers" to "Dub-HipHop-Triphop")) add(e.createPlaylist(known, n, g))
        for (g in listOf("bass house", "Dub-HipHop-Triphop", "Tribe")) add(Merge.put(null, Kinds.GENRE, g.lowercase(), Fields.of("name" to g), now++, "a"))
        for ((a, g) in listOf("Vinka" to "Tribe", "Kiretek" to "Tribe", "Panda Dub" to "Dub-HipHop-Triphop", "O.B.F" to "Dub-HipHop-Triphop")) add(e.setHome(known, a, g))
        add(e.wish(known, Item("Habstrakt", "Chicken Soup", "dQw4w9WgXcQ"), "bass house"))
        add(e.addToPlaylist(known, DUB, Item("Panda Dub", "Antilope")))
        return Library(known)
    }

    /** Ce qu'un PC envoie : une onde et des parties par morceau. */
    private fun drawings(g: Graph, lib: Library) {
        val letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val text = (lib.all + lib.wishes).joinToString("\n") { t ->
            val r = java.util.Random(t.key.hashCode().toLong())
            val wave = (0 until 200).joinToString("") { i ->
                val full = i in 50..95 || i in 125..180
                val v = (if (full) 44 else 14) + r.nextInt(18)
                "${letters[v]}${letters[if (full) v * 5 / 10 else v / 6]}${letters[v * 8 / 10]}"
            }
            "${t.key}\t$wave\t174.0|I0 D250 N480 U580 D625 O905"
        }
        kotlinx.coroutines.runBlocking { g.waves.receive("ondes-${"a".repeat(16)}.txt", text) }
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-land-xhdpi")
    fun `selecta lying down`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val lib = library()
        val g = context.graph
        val env = Env(g, PlayerLink(context, g.locator), mutableStateListOf(Screen.Shelf, Screen.Selecta), MainScope(), ShelfMemory(), {}, {}, {})
        drawings(g, lib)
        rule.mainClock.autoAdvance = false
        rule.setContent { RustubeTheme { CompositionLocalProvider(LocalLibrary provides lib) { SelectaScreen(env, lib, PlayState(lib.all, 0, playing = false)) } } }
        repeat(3) { rule.mainClock.advanceTimeBy(500); Thread.sleep(200) }
        val out = File("build/ecrans").apply { mkdirs() }
        rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, File(out, "selecta-couche.png").outputStream())
    }

    @Test
    @Config(qualifiers = "w852dp-h393dp-land-xhdpi")
    fun `every page lying down`() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val lib = library()
        val g = context.graph
        val env = Env(g, PlayerLink(context, g.locator), mutableStateListOf(Screen.Shelf), MainScope(), ShelfMemory(), {}, {}, {})
        val play = PlayState(lib.all, 0, playing = false)
        drawings(g, lib)
        rule.mainClock.autoAdvance = false
        var shown by mutableStateOf<@Composable () -> Unit>({})
        rule.setContent { RustubeTheme { CompositionLocalProvider(LocalLibrary provides lib) { Box(Modifier.fillMaxSize().background(Crypt)) { shown() } } } }
        val out = File("build/ecrans").apply { mkdirs() }
        val all = mutableListOf<Bitmap>()
        fun shot(whole: Boolean = false, what: @Composable () -> Unit) {
            shown = {
                androidx.compose.foundation.layout.Row(Modifier.fillMaxSize()) {
                    if (!whole) Rail(env)
                    Column(Modifier.weight(1f)) {
                        Box(Modifier.weight(1f)) { what() }
                        if (!whole) MiniPlayer(env, lib, play)
                    }
                }
            }
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            repeat(6) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeBy(500); Thread.sleep(250) }
            all += rule.onRoot().captureToImage().asAndroidBitmap()
        }
        shot { HomeScreen(env, lib, play) }
        shot { ShelfScreen(env, lib, play) }
        shot { env.shelf.view = 1; ShelfScreen(env, lib, play) }
        shot { PlaylistsScreen(env, lib) }
        env.stack.add(Screen.Player)
        shot { CardScreen(env, lib, play, lib.wishes[0]) }
        shot { ArtistScreen(env, lib, play, "Vinka") }
        shot { GenreScreen(env, lib, play, "Tribe") }
        shot { PlaylistScreen(env, lib, play, DUB) }
        shot(whole = true) { PlayerScreen(env, lib, play) }
        val (w, h) = all[0].width / 2 to all[0].height / 2
        val sheet = Bitmap.createBitmap(w * 2 + 10, h * 5 + 40, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(sheet)
        c.drawColor(android.graphics.Color.WHITE)
        all.forEachIndexed { i, b -> c.drawBitmap(Bitmap.createScaledBitmap(b, w, h, true), (i % 2 * (w + 10)).toFloat(), (i / 2 * (h + 10)).toFloat(), null) }
        sheet.compress(Bitmap.CompressFormat.PNG, 90, File(out, "couche.png").outputStream())
    }

    @Test
    fun screens() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val lib = library()
        val g = context.graph
        val link = PlayerLink(context, g.locator)
        val env = Env(g, link, mutableStateListOf(Screen.Shelf), MainScope(), ShelfMemory(), {}, {}, {})
        val play = PlayState(lib.all, 0, playing = false)
        var shown by mutableStateOf<@Composable () -> Unit>({})
        rule.setContent { RustubeTheme { CompositionLocalProvider(LocalLibrary provides lib) { Column(Modifier.fillMaxSize().background(Crypt)) { shown() } } } }
        fun shot(name: String, tabs: Boolean = true, what: @Composable () -> Unit) {
            shown = {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) { what() }
                    if (tabs) { MiniPlayer(env, lib, play); Tabs(env) }
                }
            }
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            repeat(6) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); rule.mainClock.advanceTimeBy(500); Thread.sleep(300) }
            val out = File("build/ecrans").apply { mkdirs() }
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, File(out, "$name.png").outputStream())
        }
        drawings(g, lib)
        rule.mainClock.autoAdvance = false
        lib.all.take(4).forEach { g.repo.notePlay(it) }
        shot("accueil") { HomeScreen(env, lib, play) }
        shot("biblio") { ShelfScreen(env, lib, play) }
        shot("recherche") { env.shelf.filter = "pathetik"; ShelfScreen(env, lib, play) }
        env.shelf.filter = ""
        shot("page-genre") { GenreScreen(env, lib, play, "Tribe") }
        shot("artistes") { env.shelf.view = 1; ShelfScreen(env, lib, play) }
        shot("playlists") { PlaylistsScreen(env, lib) }
        env.stack.add(Screen.Player)
        shot("fiche") { CardScreen(env, lib, play, lib.wishes[0]) }
        shot("artiste") { ArtistScreen(env, lib, play, "Vinka") }
        // vraies réponses de YouTube Music ; sans réseau, la page le dit
        val real = try { g.music.releases("Panda Dub") } catch (_: Exception) { emptyList() }
        shot("artiste-albums") { ArtistScreen(env, lib, play, "Panda Dub") }
        Thread.sleep(3000)
        shot("artiste-albums") { ArtistScreen(env, lib, play, "Panda Dub") }
        real.firstOrNull()?.let { r ->
            repeat(2) { shot("album") { DiscScreen(env, lib, play, r, "Panda Dub") } }
        }
        shot("attente") { WaitingScreen(env, lib, play) }
        shot("genre") { PlaylistScreen(env, lib, play, DUB) }
        shot("lecture", tabs = false) { PlayerScreen(env, lib, play) }
        shot("selecta", tabs = false) { SelectaScreen(env, lib, play) }
        // l'onde à moitié jouée : le rouge, la lumière avant la tête, le liseré de la section en cours
        shot("onde", tabs = false) {
            val o = lib.all.firstNotNullOf { g.waves.known.value[it.key] }
            Column(Modifier.padding(16.dp)) {
                for (at in listOf(0.2f, 0.55f, 1f)) {
                    Wave(o, Modifier.fillMaxWidth().height(72.dp)) { at }
                    PartNames(o, o.parts.indexOfFirst { at >= it.from && at < it.to })
                    Wave(o, Modifier.fillMaxWidth().height(46.dp), small = true) { at }
                    PartNames(o)
                }
            }
        }
        val all = listOf("accueil", "biblio", "artistes", "playlists", "fiche", "lecture", "selecta", "artiste", "attente", "genre").map { android.graphics.BitmapFactory.decodeFile("build/ecrans/$it.png") }
        val (w, h) = all[0].width / 2 to all[0].height / 2
        val sheet = Bitmap.createBitmap(w * 5 + 40, h * 2 + 10, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(sheet)
        c.drawColor(android.graphics.Color.WHITE)
        all.forEachIndexed { i, b -> c.drawBitmap(Bitmap.createScaledBitmap(b, w, h, true), (i % 5 * (w + 10)).toFloat(), (i / 5 * (h + 10)).toFloat(), null) }
        sheet.compress(Bitmap.CompressFormat.PNG, 90, File("build/ecrans/planche.png").outputStream())
    }
}
