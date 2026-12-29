package com.rustube.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rustube.app.Graph
import com.rustube.app.graph
import com.rustube.app.play.PlayNotes
import com.rustube.app.play.PlayState
import com.rustube.app.play.PlayerLink
import com.rustube.app.sync.Auth
import com.rustube.core.Item
import com.rustube.core.Library
import com.rustube.core.Refused
import com.rustube.core.Release
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Les écrans. */
sealed interface Screen {
    data object Home : Screen
    data object Bangerz : Screen
    data object Shelf : Screen
    data object Selecta : Screen
    data object Playlists : Screen
    data class PlaylistPage(val id: String) : Screen
    data class Card(val item: Item) : Screen
    data class Artist(val name: String) : Screen
    data class Disc(val release: Release, val artist: String) : Screen
    data class Genre(val name: String) : Screen
    data object Player : Screen
    data object Account : Screen
    /** La file de téléchargement du PC. */
    data object Waiting : Screen
}

/** Ce dont tous les écrans ont besoin. */
class Env(
    val g: Graph,
    val link: PlayerLink,
    val stack: SnapshotStateList<Screen>,
    val scope: CoroutineScope,
    val shelf: ShelfMemory,
    private val say: (String) -> Unit,
    /** Lance la connexion à Google. */
    val connect: () -> Unit,
    private val beforePlay: () -> Unit,
) {
    fun open(screen: Screen) {
        if (stack.lastOrNull() != screen) stack.add(screen)
    }

    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    /** Change d'onglet. */
    fun tab(screen: Screen) {
        stack.clear()
        stack.add(screen)
    }

    /** Montre une phrase quelques secondes. */
    fun note(text: String) = say(text)

    /** Joue une liste à partir d'un de ses morceaux. */
    fun play(items: List<Item>, start: Int = 0) {
        beforePlay()
        link.play(items.map(g.repo::complete), start)
    }

    fun flame(item: Item) = act { g.repo.toggleFlame(g.repo.complete(item)) }

    /** Fait un geste qui écrit dans la bibliothèque ; un refus est dit à l'utilisateur. */
    fun act(done: String = "", what: suspend () -> Boolean) {
        scope.launch {
            try {
                val changed = what()
                if (done.isNotEmpty()) note(if (changed) done else "C'est déjà fait.")
            } catch (e: Refused) {
                note(e.message ?: "Impossible.")
            } catch (e: Exception) {
                note("Ça n'a pas marché. Réessaie.")
            }
        }
    }
}

class MainActivity : ComponentActivity() {
    private lateinit var link: PlayerLink

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // fond sombre partout : les pictogrammes du système restent clairs
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        link = PlayerLink(this, graph.locator)
        setContent {
            RustubeTheme {
                val lib by graph.repo.library.collectAsStateWithLifecycle()
                CompositionLocalProvider(LocalLibrary provides lib) { Root(graph, link) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        link.connect()
        graph.updater.check()
    }

    override fun onDestroy() {
        link.release()
        super.onDestroy()
    }
}

@Composable
private fun Root(g: Graph, link: PlayerLink) {
    val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
    val scope = rememberCoroutineScope()
    val shelf = remember { ShelfMemory() }
    var note by remember { mutableStateOf("") }
    var noteId by remember { mutableStateOf(0) }
    val context = androidx.compose.ui.platform.LocalContext.current

    // la réponse de l'écran de Google
    val google = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        scope.launch {
            when (val step = withContext(Dispatchers.IO) { g.auth.finish(result.data) }) {
                is Auth.Step.Done -> { g.syncer.connected(); note = "Google Drive connecté."; noteId++ }
                is Auth.Step.Failed -> { note = step.message; noteId++ }
                is Auth.Step.Ask -> Unit
            }
        }
    }
    val connect: () -> Unit = {
        scope.launch {
            when (val step = withContext(Dispatchers.IO) { g.auth.begin() }) {
                is Auth.Step.Done -> { g.syncer.connected(); note = "Google Drive connecté."; noteId++ }
                is Auth.Step.Ask -> google.launch(IntentSenderRequest.Builder(step.intent.intentSender).build())
                is Auth.Step.Failed -> { note = step.message; noteId++ }
            }
        }
    }
    // la notification du lecteur a besoin d'un accord sur Android 13 et plus ; la musique joue même sans
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var asked by remember { mutableStateOf(false) }
    val beforePlay: () -> Unit = {
        if (!asked && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            asked = true
            notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val env = remember { Env(g, link, stack, scope, shelf, { note = it; noteId++ }, connect, beforePlay) }

    LaunchedEffect(noteId) {
        if (note.isNotEmpty()) {
            delay(4_000)
            note = ""
        }
    }
    BackHandler(enabled = stack.size > 1) { env.back() }
    // l'écoute rapide ne vit que dans Selecta : une appli rouverte ailleurs joue les morceaux en entier
    LaunchedEffect(Unit) { if (stack.lastOrNull() != Screen.Selecta) com.rustube.app.play.PlayNotes.quick.value = false }

    val lib by g.repo.library.collectAsStateWithLifecycle()
    val play by link.state.collectAsStateWithLifecycle()
    val error by PlayNotes.error.collectAsStateWithLifecycle()
    val screen = stack.lastOrNull() ?: Screen.Home

    // l'onde du morceau qui joue, puis celles des deux suivants
    LaunchedEffect(play.queue, play.index, play.playing) { if (play.playing) g.waves.play(play.queue.drop(play.index).take(3)) }

    // ces pages commencent par une image qui monte jusqu'en haut de l'écran
    val tall = screen is Screen.Card || screen is Screen.Artist || screen is Screen.Disc || screen is Screen.Genre || screen is Screen.PlaylistPage || screen == Screen.Player && play.current != null
    val around = if (tall) WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom) else WindowInsets.safeDrawing
    val whole = screen == Screen.Player || screen == Screen.Selecta
    val side = lying()
    Row(Modifier.fillMaxSize().background(Crypt).windowInsetsPadding(around)) {
        // couché, les onglets passent à gauche : la hauteur est rare
        if (side && !whole) Rail(env)
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (screen) {
                    Screen.Home -> HomeScreen(env, lib, play)
                    Screen.Bangerz -> BangerzScreen(env, lib, play)
                    Screen.Shelf -> ShelfScreen(env, lib, play)
                    Screen.Selecta -> SelectaScreen(env, lib, play)
                    Screen.Playlists -> PlaylistsScreen(env, lib)
                    is Screen.PlaylistPage -> PlaylistScreen(env, lib, play, screen.id)
                    is Screen.Card -> CardScreen(env, lib, play, screen.item)
                    is Screen.Artist -> ArtistScreen(env, lib, play, screen.name)
                    is Screen.Disc -> DiscScreen(env, lib, play, screen.release, screen.artist)
                    is Screen.Genre -> GenreScreen(env, lib, play, screen.name)
                    Screen.Player -> PlayerScreen(env, lib, play)
                    Screen.Account -> AccountScreen(env)
                    Screen.Waiting -> WaitingScreen(env, lib, play)
                }
            }
            if (error.isNotEmpty()) Banner(error, strong = true) { PlayNotes.error.value = "" }
            if (note.isNotEmpty()) Banner(note, strong = false) { note = "" }
            if (!whole && play.current != null) MiniPlayer(env, lib, play)
            if (!whole && !side) Tabs(env)
        }
    }
}

/** Une phrase pour l'utilisateur ; un appui la ferme. */
@Composable
private fun Banner(text: String, strong: Boolean, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).clip(RoundedCornerShape(6.dp)).background(if (strong) Flame else Slab).clickable(onClick = onClose).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), color = if (strong) OnFlame else Bone, fontSize = 14.sp)
        Spacer(Modifier.width(8.dp))
        Icon(Glyph.CLOSE, if (strong) OnFlame else Muted, 18.dp)
    }
}

/** Le morceau en cours, toujours sous la main : un appui ouvre le lecteur. */
@Composable
fun MiniPlayer(env: Env, lib: Library, play: PlayState) {
    val item = play.current ?: return
    Row(
        Modifier.fillMaxWidth().background(Slab).clickable { env.open(Screen.Player) }.padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Face(env, item, Modifier.size(44.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, color = Bone, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (play.loading) "Chargement…" else item.artist, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        FlameTap(lib.isLit(item)) { env.flame(item) }
        IconTap(if (play.playing) Glyph.PAUSE else Glyph.PLAY, if (play.playing) "Pause" else "Lecture", OnFlame, Flame) { env.link.toggle() }
        IconTap(Glyph.NEXT, "Morceau suivant") { env.link.next() }
    }
}

private val TABS = listOf(
    Triple(Screen.Home, Glyph.HOME, "Accueil"),
    Triple(Screen.Shelf, Glyph.SHELF, "Biblio"),
    Triple(Screen.Playlists, Glyph.LIST, "Playlists"),
)

@Composable
private fun Tab(env: Env, tab: Screen, glyph: Glyph, name: String, modifier: Modifier) {
    val on = (env.stack.firstOrNull() ?: Screen.Home) == tab
    Column(modifier.clickable { env.tab(tab) }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(glyph, if (on) Bone else Muted, 22.dp)
        Text(name, color = if (on) Bone else Muted, fontSize = 11.sp)
    }
}

@Composable
fun Tabs(env: Env) {
    Row(Modifier.fillMaxWidth().background(Field).height(58.dp), verticalAlignment = Alignment.CenterVertically) {
        for ((tab, glyph, name) in TABS) Tab(env, tab, glyph, name, Modifier.weight(1f))
    }
}

/** Les mêmes onglets, à la verticale, quand le téléphone est couché. */
@Composable
fun Rail(env: Env) {
    Column(Modifier.width(72.dp).fillMaxHeight().background(Field), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
        for ((tab, glyph, name) in TABS) Tab(env, tab, glyph, name, Modifier.fillMaxWidth())
    }
}

/** L'en-tête d'un écran qu'on quitte par une flèche. */
@Composable
fun Header(env: Env, title: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (env.stack.size > 1) IconTap(Glyph.BACK, "Retour") { env.back() } else Spacer(Modifier.size(12.dp))
        Title(title, Modifier.weight(1f).padding(start = 4.dp))
        if (action != null) action()
    }
}
