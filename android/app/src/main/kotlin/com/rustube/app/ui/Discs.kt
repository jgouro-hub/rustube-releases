package com.rustube.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.rustube.app.play.PlayState
import com.rustube.core.Item
import com.rustube.core.Library
import com.rustube.core.Release
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Ce que YouTube Music a déjà répondu : revenir d'un album ne redemande rien. */
private val known = ConcurrentHashMap<String, List<Release>>()
private val opened = ConcurrentHashMap<String, List<Item>>()

/** Dans la page d'un artiste : ses albums, puis ses singles et EP, à faire défiler. */
@Composable
fun Releases(env: Env, name: String) {
    var list by remember(name) { mutableStateOf(known[name]) }
    var failed by remember(name) { mutableStateOf(false) }
    var turn by remember(name) { mutableIntStateOf(0) }
    LaunchedEffect(name, turn) {
        if (list != null) return@LaunchedEffect
        failed = false
        val l = withContext(Dispatchers.IO) { try { env.g.music.releases(name) } catch (_: Exception) { null } }
        if (l == null) failed = true else { known[name] = l; list = l }
    }
    val all = list
    when {
        failed -> { Title("Albums", small = true); Again("Ses albums n'ont pas pu être lus.") { turn++ } }
        all == null -> { Title("Albums", small = true); Hint("Recherche…", Modifier.padding(vertical = 8.dp)) }
        all.isEmpty() -> { Title("Albums", small = true); Hint("Aucun album trouvé sur YouTube Music.", Modifier.padding(vertical = 8.dp)) }
        else -> for ((title, l) in listOf("Albums" to all.filter { it.album }, "Singles et EP" to all.filter { !it.album })) if (l.isNotEmpty()) {
            Title(title, small = true)
            LazyRow(Modifier.padding(top = 8.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(l, key = { it.id }) { r -> Sleeve(r) { env.open(Screen.Disc(r, name)) } }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun Again(text: String, onClick: () -> Unit) = Column(Modifier.padding(vertical = 8.dp)) {
    Hint(text)
    Spacer(Modifier.height(8.dp))
    PlainButton("Réessayer") { onClick() }
}

@Composable
private fun Sleeve(r: Release, onClick: () -> Unit) = Column(Modifier.width(128.dp).clickable(onClick = onClick)) {
    Box(Modifier.size(128.dp).clip(RoundedCornerShape(4.dp)).background(Slab), contentAlignment = Alignment.Center) {
        Icon(Glyph.DISC, Edge, 40.dp)
        if (r.cover.isNotEmpty()) AsyncImage(r.cover, null, Modifier.size(128.dp), contentScale = ContentScale.Crop)
    }
    Text(r.title, Modifier.padding(top = 6.dp), color = Bone, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (r.about.isNotEmpty()) Hint(r.about)
}

/** Un album : l'écouter, ou le faire télécharger par le PC, en entier ou titre par titre. */
@Composable
fun DiscScreen(env: Env, lib: Library, play: PlayState, r: Release, who: String) {
    var songs by remember(r.id) { mutableStateOf(opened[r.id]) }
    var failed by remember(r.id) { mutableStateOf(false) }
    var turn by remember(r.id) { mutableIntStateOf(0) }
    var picking by remember(r.id) { mutableStateOf(false) }
    LaunchedEffect(r.id, turn) {
        if (songs != null) return@LaunchedEffect
        failed = false
        val l = withContext(Dispatchers.IO) { try { env.g.music.songs(r, who).map { Item.of(it) } } catch (_: Exception) { emptyList() } }
        if (l.isEmpty()) failed = true else { opened[r.id] = l; songs = l }
    }
    val list = songs.orEmpty()
    val left = list.filter { !lib.isHad(it) && !lib.isWished(it) }
    Paged(env, 1.15f, { m -> Hero(listOf(r.cover).filter { it.isNotEmpty() }, r.title, who, m) { env.open(Screen.Artist(who)) } }) { hero ->
        Tracks(env, lib, play, list, compact = true, top = {
            Column {
                hero?.invoke()
                Column(Modifier.padding(horizontal = 14.dp)) {
                    if (r.about.isNotEmpty()) Hint(r.about, Modifier.padding(bottom = 10.dp))
                    when {
                        failed -> Again("Ses titres n'ont pas pu être lus.") { turn++ }
                        songs == null -> Hint("Recherche…", Modifier.padding(vertical = 8.dp))
                        else -> {
                            MainButton("Écouter", Modifier.fillMaxWidth(), Glyph.PLAY) { env.play(list) }
                            Spacer(Modifier.height(10.dp))
                            when {
                                left.isNotEmpty() -> PlainButton(
                                    if (left.size == list.size) "Télécharger sur le PC" else if (left.size == 1) "Télécharger le titre qui manque" else "Télécharger les ${left.size} titres qui manquent",
                                    Modifier.fillMaxWidth(), Glyph.DOWN,
                                ) { if (lib.genres.isEmpty() || lib.homeOf(who).isNotEmpty()) env.wishAll(lib, left, who, "") else picking = true }
                                list.any(lib::isWished) -> PlainButton("Dans la file de téléchargement", Modifier.fillMaxWidth(), Glyph.WAITING, on = true) { env.open(Screen.Waiting) }
                                else -> Hint("Tout l'album est sur ton PC.")
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
            }
        }, extra = { WishTap(env, lib, it) })
    }
    if (picking) WishDialog(lib, who, "", true, onClose = { picking = false }) { dir -> env.wishAll(lib, left, who, dir); picking = false }
}

/** Confirme un envoi au PC. `about` : ce qui part ; `ask` : il faut aussi choisir le genre de l'artiste. */
@Composable
private fun WishDialog(lib: Library, who: String, about: String, ask: Boolean, onClose: () -> Unit, onDone: (String) -> Unit) {
    var dir by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Slab,
        title = { Text("Télécharger sur le PC", color = Bone) },
        text = {
            Column {
                if (about.isNotEmpty()) Hint(about)
                if (ask) {
                    if (about.isNotEmpty()) Spacer(Modifier.height(12.dp))
                    Hint("Dans quel genre ranger $who ? Ses prochains sons iront au même endroit.")
                    Spacer(Modifier.height(12.dp))
                    GenrePick(lib, dir) { dir = it }
                }
            }
        },
        confirmButton = { MainButton("Ajouter à la file") { onDone(dir) } },
        dismissButton = { PlainButton("Annuler") { onClose() } },
    )
}

/** Tous les titres d'un artiste, d'un coup, dans la file de téléchargement du PC. */
@Composable
fun WholeArtist(env: Env, lib: Library, name: String) {
    var looking by remember(name) { mutableStateOf(false) }
    var found by remember(name) { mutableStateOf<List<Item>?>(null) }
    var doubt by remember(name) { mutableStateOf(false) }
    PlainButton(if (looking) "Recherche de tous ses titres…" else "Tout télécharger sur le PC", Modifier.fillMaxWidth(), Glyph.DOWN) {
        if (!looking) {
            looking = true
            env.scope.launch {
                val all = withContext(Dispatchers.IO) { try { env.g.music.all(name).map { Item.of(it) } } catch (_: Exception) { null } }
                looking = false
                val left = all?.filter { !lib.isHad(it) && !lib.isWished(it) }
                when {
                    all == null -> env.note("La liste de ses titres n'a pas pu être lue. Vérifie le réseau.")
                    all.isEmpty() -> env.note("$name est introuvable sur YouTube Music.")
                    left!!.isEmpty() -> env.note("Tous ses titres sont déjà sur ton PC ou dans la file.")
                    else -> {
                        // deux artistes peuvent porter le même nom : les siens doivent s'y retrouver
                        val own = lib.by(name)
                        val ids = all.flatMap { listOf(it.key, it.video) }.toSet()
                        doubt = own.isNotEmpty() && own.none { it.key in ids || env.g.repo.complete(it).video in ids }
                        found = left
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    found?.let { l ->
        val n = if (l.size > 1) "${l.size} titres de $name que tu n'as pas encore." else "Un titre de $name que tu n'as pas encore."
        val some = " Par exemple : " + l.take(3).joinToString(", ") { it.title } + "."
        val warn = if (doubt) "\n\nAttention : aucun des titres que tu as de $name n'y figure. C'est peut-être un autre artiste du même nom." else ""
        WishDialog(lib, name, n + some + warn, lib.genres.isNotEmpty() && lib.homeOf(name).isEmpty(), onClose = { found = null }) { dir -> env.wishAll(lib, l, name, dir); found = null }
    }
}

/** Met ces titres dans la file du PC. `dir` : le genre qu'on vient de choisir pour l'artiste ; vide, le sien. */
private fun Env.wishAll(lib: Library, items: List<Item>, who: String, dir: String) {
    val where = dir.ifEmpty { lib.homeOf(who) }
    val n = if (items.size > 1) "${items.size} titres ajoutés." else "Titre ajouté."
    act(if (where.isEmpty()) "$n Ton PC les téléchargera." else "$n Direction $where, sur ton PC.") {
        if (dir.isNotEmpty()) g.repo.setHome(who, dir)
        // un invité garde peut-être son propre genre : l'album, lui, reste ensemble
        items.map { g.repo.wish(it, where.substringBefore('/').takeIf { _ -> lib.homeOf(it.artist) != where }.orEmpty(), who) }.any { it }
    }
}
