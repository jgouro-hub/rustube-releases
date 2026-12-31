package com.rustube.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.rustube.app.R
import com.rustube.app.play.Media
import com.rustube.app.play.PlayState
import com.rustube.core.Item
import com.rustube.core.Library
import com.rustube.core.Recents
import com.rustube.core.Neighbor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** Une liste de morceaux, en cartes ou en lignes courtes (`compact`) : un appui ouvre la fiche, le bouton joue la liste à partir de là. */
@Composable
fun Tracks(env: Env, lib: Library, play: PlayState, items: List<Item>, modifier: Modifier = Modifier, top: (@Composable () -> Unit)? = null, more: (LazyListScope.() -> Unit)? = null, extra: (@Composable (Item) -> Unit)? = null, compact: Boolean = false) {
    val now = play.current?.key
    LazyColumn(modifier.fillMaxSize()) {
        if (top != null) item { top() }
        itemsIndexed(items) { i, item ->
            if (compact) TrackRow(env, item, lib.isLit(item), item.key == now, onOpen = { env.open(Screen.Card(item)) }, onPlay = { env.play(items, i) }, onFlame = { env.flame(item) }, extra = { extra?.invoke(item) })
            else TrackCard(
                env, item, lib.isLit(item), item.key == now,
                onOpen = { env.open(Screen.Card(item)) },
                onPlay = { env.play(items, i) },
                onFlame = { env.flame(item) },
                extra = { extra?.invoke(item) },
            )
        }
        if (more != null) more()
        item { Spacer(Modifier.height(12.dp)) }
    }
}

// ---------- accueil ----------

@Composable
fun HomeScreen(env: Env, lib: Library, play: PlayState) {
    val connected by env.g.auth.connected.collectAsStateWithLifecycle()
    val sync by env.g.syncer.status.collectAsStateWithLifecycle()
    val sort = remember(lib) { lib.toSort(System.currentTimeMillis()) }
    val head: @Composable () -> Unit = {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.skull), null, Modifier.size(44.dp))
                Spacer(Modifier.width(8.dp))
                Text("RUSTUBE", Modifier.weight(1f), color = Bone, fontFamily = Anton, fontSize = 28.sp)
                IconTap(Glyph.CLOUD, "Google Drive et synchronisation", if (connected && !sync.denied) Bone else Muted) { env.open(Screen.Account) }
            }
            UpdateCard(env)
            if (!connected) {
                Column(Modifier.padding(14.dp).clip(RoundedCornerShape(12.dp)).background(Slab).padding(14.dp)) {
                    Text("Connecte ton Google Drive pour retrouver tes bangers et tes playlists sur tous tes appareils.", color = Bone, fontSize = 15.sp)
                    Spacer(Modifier.height(10.dp))
                    MainButton("Connecter Google Drive") { env.connect() }
                }
            } else if (sync.denied) {
                Column(Modifier.padding(14.dp).clip(RoundedCornerShape(12.dp)).background(Slab).padding(14.dp)) {
                    Text("Reconnexion nécessaire : Google demande de nouveau ton accord.", color = Bone, fontSize = 15.sp)
                    Spacer(Modifier.height(10.dp))
                    MainButton("Reconnecter") { env.connect() }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Shortcut(Glyph.FLAME, "Bangers", lib.flames.size, Modifier.weight(1f)) { env.open(Screen.Bangerz) }
                Shortcut(Glyph.LIST, "Playlists", lib.playlists.size, Modifier.weight(1f)) { env.tab(Screen.Playlists) }
            }
            GenreTiles(env, lib)
            WaitingCard(env, lib)
            Replay(env, lib)
        }
    }
    val sorting: @Composable () -> Unit = {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Title("À trier", Modifier.weight(1f), small = true)
                if (sort.isNotEmpty()) MainButton("Selecta", glyph = Glyph.FLAME) { env.play(sort); env.open(Screen.Selecta) }
            }
            if (sort.isEmpty()) {
                Hint(
                    if (connected) "Rien à trier. Les morceaux téléchargés sur ton PC ces 30 derniers jours arrivent ici."
                    else "Rien à trier pour l'instant. Tes sons arrivent ici une fois ton Google Drive connecté.",
                    Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
    val extra: @Composable (Item) -> Unit = { item -> IconTap(Glyph.CHECK, "Marquer comme écouté", Muted) { env.act { env.g.repo.markHeard(item.key) } } }
    if (lying()) Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(0.4f).fillMaxHeight().verticalScroll(rememberScrollState())) { head() }
        Tracks(env, lib, play, sort, Modifier.weight(0.6f), top = sorting, extra = extra)
    } else Tracks(env, lib, play, sort, top = { Column { head(); sorting() } }, extra = extra)
}

/** Repartir en écoute : les playlists qui servent, puis les derniers morceaux joués ici. */
@Composable
private fun Replay(env: Env, lib: Library) {
    val songs by env.g.repo.played.collectAsStateWithLifecycle()
    val when_ by env.g.repo.playedLists.collectAsStateWithLifecycle()
    val lists = remember(lib, when_) { Recents.lists(lib.playlists, when_).take(8) }
    if (lists.isNotEmpty()) {
        Title("Playlists récentes", Modifier.padding(start = 14.dp, top = 12.dp), small = true)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (p in lists) Square(env, p.tracks.first(), p.name, count(p.tracks.size), { env.open(Screen.PlaylistPage(p.id)) }) { env.play(p.tracks); env.g.repo.noteList(p.id) }
        }
    }
    if (songs.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Title("Derniers joués", Modifier.weight(1f), small = true)
            PlainButton("Tout réécouter", glyph = Glyph.PLAY) { env.play(songs) }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            songs.take(15).forEachIndexed { i, s -> Square(env, s, s.title, s.artist, { env.open(Screen.Card(s)) }) { env.play(songs, i) } }
        }
    }
}

/** Une pochette et ses deux lignes : un appui l'ouvre, son icône la lance. */
@Composable
private fun Square(env: Env, item: Item, title: String, under: String, onOpen: () -> Unit, onPlay: () -> Unit) = Column(Modifier.width(112.dp).clickable(onClick = onOpen)) {
    Box(Modifier.size(112.dp)) {
        Cover(env, item, Modifier.size(112.dp), corner = 4.dp)
        Box(Modifier.align(Alignment.BottomEnd).padding(6.dp)) { IconTap(Glyph.PLAY, "Écouter $title", Bone, androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.6f), size = 40.dp, icon = 22.dp) { onPlay() } }
    }
    Text(title, Modifier.padding(top = 6.dp), color = Bone, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (under.isNotEmpty()) Text(under, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Une nouvelle version : rien à voir tant qu'il n'y en a pas. */
@Composable
private fun UpdateCard(env: Env) {
    val up by env.g.updater.state.collectAsStateWithLifecycle()
    val v = up.found ?: return
    Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Slab).padding(14.dp)) {
        Text("Rustube ${v.name} est sortie.", color = Bone, fontSize = 15.sp)
        Hint(up.note.ifEmpty { "L'appli se ferme pour s'installer. Rouvre-la ensuite, rien n'est perdu." })
        Spacer(Modifier.height(10.dp))
        if (up.busy) Hint(if (up.part < 1f) "Téléchargement… ${(up.part * 100).toInt()} %" else "Installation…")
        else MainButton("Mettre à jour") { env.g.updater.install() }
    }
}

@Composable
private fun Shortcut(glyph: Glyph, name: String, count: Int, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.clip(RoundedCornerShape(12.dp)).background(Slab).clickable(onClick = onClick).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(glyph, if (glyph == Glyph.FLAME) Flame else Bone, 22.dp)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(name, color = Bone, fontSize = 16.sp)
            Text("$count", color = Muted, fontSize = 13.sp)
        }
    }
}

// ---------- Bangers ----------

@Composable
fun BangerzScreen(env: Env, lib: Library, play: PlayState) {
    Column(Modifier.fillMaxSize()) {
        Header(env, "Bangers") { if (lib.flames.isNotEmpty()) MainButton("Écouter", glyph = Glyph.PLAY) { env.play(lib.flames) } }
        if (lib.flames.isEmpty()) Hint("Aucun banger pour l'instant. Écoute, et touche la flamme quand ça te plaît.", Modifier.padding(14.dp))
        Tracks(env, lib, play, lib.flames)
    }
}

// ---------- playlists ----------

@Composable
fun PlaylistsScreen(env: Env, lib: Library) {
    var creating by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Header(env, "Playlists") { MainButton("Nouvelle", glyph = Glyph.PLUS) { creating = true } }
        if (lib.playlists.isEmpty()) Hint("Aucune playlist. Crée-en une, puis ajoute des morceaux depuis leur fiche.", Modifier.padding(14.dp))
        val genre = env.shelf.genre.takeIf { it in lib.genres } ?: ""
        GenreBar(lib, genre) { env.shelf.genre = it }
        // rangées par genre, comme sur le PC
        val lists = lib.playlists.filter { genre.isEmpty() || it.dir.substringBefore('/') == genre }.sortedBy { it.dir.lowercase() }
        if (lists.isEmpty() && lib.playlists.isNotEmpty()) Hint("Aucune playlist dans $genre.", Modifier.padding(14.dp))
        LazyVerticalGrid(GridCells.Adaptive(330.dp), Modifier.fillMaxSize()) {
            items(lists, key = { it.id }) { p ->
                Column {
                Row(Modifier.fillMaxWidth().clickable { env.open(Screen.PlaylistPage(p.id)) }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (p.tracks.isEmpty()) Icon(Glyph.LIST, Muted, 22.dp, Modifier.padding(15.dp)) else Cover(env, p.tracks.first(), Modifier.size(52.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, color = Bone, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val where = if (p.dir.isEmpty()) "" else "${p.dir}  ·  "
                        Text(where + count(p.tracks.size), color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Line()
                }
            }
        }
    }
    if (creating) NameDialog(lib, "Créer", env.shelf.genre, onClose = { creating = false }) { name, dir ->
        env.act("Playlist créée.") { env.g.repo.createPlaylist(name, dir).isNotEmpty() }
        creating = false
    }
}

internal fun count(n: Int) = when (n) {
    0 -> "vide"
    1 -> "1 morceau"
    else -> "$n morceaux"
}

@Composable
/** Nom et genre d'une nouvelle playlist : sur le PC, elle sera un dossier de ce genre. */
fun NameDialog(lib: Library, verb: String, genre: String, onClose: () -> Unit, onDone: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var dir by remember { mutableStateOf(genre.takeIf { it in lib.genres } ?: "") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Nouvelle playlist", color = Bone) },
        text = {
            Column {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, placeholder = { Text("Son nom", color = Muted) })
                Spacer(Modifier.height(12.dp))
                GenrePick(lib, dir) { dir = if (it == dir) "" else it }
            }
        },
        confirmButton = { if (name.isNotBlank() && (dir.isNotEmpty() || lib.genres.isEmpty())) MainButton(verb) { onDone(name, dir) } },
        dismissButton = { PlainButton("Annuler") { onClose() } },
        containerColor = Slab,
    )
}

@Composable
fun PlaylistScreen(env: Env, lib: Library, play: PlayState, id: String) {
    val p = lib.playlists.firstOrNull { it.id == id }
    if (p == null) return Box(Modifier.fillMaxSize()) {
        Hint("Cette playlist n'existe plus.", Modifier.align(Alignment.Center))
        BackOver(env)
    }
    val video = p.tracks.map { env.g.repo.complete(it).video }.firstOrNull { it.isNotEmpty() }
    Paged(env, 1.4f, { m -> Hero(covers(video ?: ""), p.name, listOf(p.dir, count(p.tracks.size)).filter { it.isNotEmpty() }.joinToString(", "), m) }) { hero ->
        Tracks(env, lib, play, p.tracks, top = {
            Column {
                hero?.invoke()
                if (p.tracks.isEmpty()) Hint("Ajoute des morceaux depuis leur fiche ou depuis Selecta.", Modifier.padding(14.dp))
                else Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MainButton("Écouter", Modifier.weight(1f), Glyph.PLAY) { env.play(p.tracks); env.g.repo.noteList(p.id) }
                    PlainButton("Selecta", Modifier.weight(1f), Glyph.FLAME) { env.play(p.tracks); env.g.repo.noteList(p.id); env.open(Screen.Selecta) }
                }
            }
        }, extra = { item ->
            IconTap(Glyph.CLOSE, "Retirer de la playlist", Muted, icon = 18.dp) { env.act("Retiré de « ${p.name} ».") { env.g.repo.removeFromPlaylist(p.id, item.key) } }
        })
    }
}

/** Les images d'une vidéo, de la plus grande à la plus sûre. */
internal fun covers(video: String): List<String> = if (video.isEmpty()) emptyList() else listOf(Media.wide(video), Media.cover(video))

// ---------- fiche d'un morceau ----------

@Composable
fun CardScreen(env: Env, lib: Library, play: PlayState, item: Item) {
    val full = remember(item, lib) { env.g.repo.complete(item) }
    var picking by remember { mutableStateOf(false) }
    val lit = lib.isLit(item)
    val heard = lib.isHeard(item)
    val inLists = remember(item, lib) { lib.listsWith(item.key) }
    var wishing by remember { mutableStateOf(false) }
    val low = lying()
    // sa fiche est ouverte : si aucun PC n'a envoyé son onde, le téléphone la fait
    LaunchedEffect(item.key) { delay(400); env.g.waves.want(full) }
    val wave: @Composable () -> Unit = {
        if (play.current?.key == item.key) WaveBar(env, play, item, 64.dp, bpm = false)
        else {
            val o = outline(env, full)
            Column {
                Box {
                    Wave(o, Modifier.fillMaxWidth().height(64.dp)) { 0f }
                    Box(Modifier.fillMaxWidth().height(lineOf(64.dp))) { Tag(item.duration, Bone, Modifier.align(Alignment.BottomEnd)) }
                }
                PartNames(o)
            }
        }
    }
    Paged(env, 1.15f, { m ->
        Hero(covers(full.video), item.title.ifEmpty { "Sans titre" }, item.artist, m, foot = if (low) null else wave) { env.open(Screen.Artist(com.rustube.core.Keys.splitArtists(item.artist).firstOrNull() ?: item.artist)) }
    }) { hero ->
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        hero?.invoke()
        run {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Spacer(Modifier.height(6.dp))
                if (low) wave()
                outline(env, full)?.bpm?.takeIf { it > 0 }?.let { Hint("${it.roundToInt()} BPM", Modifier.padding(top = 6.dp)) }
                Spacer(Modifier.height(12.dp))
                if (lib.genres.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { GenreChips(env, lib, full) }
                    Spacer(Modifier.height(12.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    MainButton("Écouter", Modifier.weight(1f), Glyph.PLAY) { env.play(listOf(item)) }
                    PlainButton("Banger", Modifier.weight(1f), if (lit) Glyph.FLAME else Glyph.FLAME_OFF, on = lit) { env.flame(item) }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PlainButton("Lire ensuite", Modifier.weight(1f)) { env.link.playNext(full); env.note("Il passera juste après.") }
                    PlainButton("À la file", Modifier.weight(1f)) { env.link.enqueue(full); env.note("Ajouté à la fin de la file.") }
                }
                Spacer(Modifier.height(10.dp))
                val wished = lib.isWished(item)
                if (!lib.isHad(item)) {
                    PlainButton(if (wished) "Dans la file de téléchargement" else "Télécharger sur le PC", Modifier.fillMaxWidth(), if (wished) Glyph.WAITING else Glyph.DOWN, on = wished) {
                        if (wished) env.act("Retiré de la file.") { env.g.repo.unwish(item.key) }
                        else if (lib.genres.isEmpty()) env.wish(lib, full)
                        else wishing = true
                    }
                    Spacer(Modifier.height(10.dp))
                }
                PlainButton("Ajouter à une playlist", Modifier.fillMaxWidth(), Glyph.PLUS) { picking = true }
                Spacer(Modifier.height(10.dp))
                PlainButton(if (heard) "Écouté : remettre à trier" else "Marquer comme écouté", Modifier.fillMaxWidth(), Glyph.CHECK, on = heard) {
                    env.act { if (heard) env.g.repo.unmarkHeard(item.key) else env.g.repo.markHeard(item.key) }
                }
                if (inLists.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Hint("Dans : " + lib.playlists.filter { it.id in inLists }.joinToString(", ") { it.name })
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
    }
    if (wishing) WishDialog(env, lib, full) { wishing = false }
    if (picking) PlaylistPicker(env, lib, full) { picking = false }
}

/** Choisir la playlist où ranger un morceau, ou en créer une. */
@Composable
internal fun PlaylistPicker(env: Env, lib: Library, track: Item, onClose: () -> Unit) {
    var name by remember { mutableStateOf("") }
    // celles de son genre ; les autres sur demande
    val own = lib.genreOf(track)
    var genre by remember { mutableStateOf(own) }
    var wide by remember { mutableStateOf(false) }
    val near = (lib.listsOf(own) + lib.looseLists()).distinctBy { it.id }
    val others = lib.playlists - near.toSet()
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Slab,
        title = { Text("Ajouter à…", color = Bone) },
        text = {
            LazyColumn {
                itemsIndexed(if (wide) near + others else near) { _, p ->
                    Text(if (wide && p.dir.isNotEmpty()) "${p.name}  ·  ${p.dir}" else p.name, Modifier.fillMaxWidth().clickable {
                        env.act("Ajouté à « ${p.name} ».") { env.g.repo.addToPlaylist(p.id, track) }
                        onClose()
                    }.padding(vertical = 12.dp), color = Bone, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Line()
                }
                item {
                    if (!wide && others.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        PlainButton("Autres genres (${others.size})") { wide = true }
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, placeholder = { Text(if (genre.isEmpty()) "Nouvelle playlist" else "Nouvelle playlist dans $genre", color = Muted) })
                    if (own.isEmpty() && lib.genres.isNotEmpty() && name.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        GenrePick(lib, genre) { genre = it }
                    }
                }
            }
        },
        confirmButton = {
            if (name.isNotBlank() && (genre.isNotEmpty() || lib.genres.isEmpty())) MainButton("Créer et ajouter") {
                val wanted = name
                env.act("Playlist créée, morceau ajouté.") {
                    val id = env.g.repo.createPlaylist(wanted, genre)
                    env.g.repo.addToPlaylist(id, track)
                }
                onClose()
            }
        },
        dismissButton = { PlainButton("Fermer") { onClose() } },
    )
}

// ---------- fiche d'un artiste ----------

@Composable
fun ArtistScreen(env: Env, lib: Library, play: PlayState, name: String) {
    var near by remember(name) { mutableStateOf<List<Neighbor>?>(null) }
    var photo by remember(name) { mutableStateOf("") }
    var songs by remember(name) { mutableStateOf<List<Item>?>(null) }
    LaunchedEffect(name) {
        launch {
            near = withContext(Dispatchers.IO) {
                try { env.g.deezer.find(name)?.let { photo = it.picture; env.g.deezer.related(it.id) } ?: emptyList() } catch (_: Exception) { emptyList() }
            }
        }
        songs = withContext(Dispatchers.IO) {
            try { env.g.music.search(name).map { Item.of(it) } } catch (_: Exception) { emptyList() }
        }
    }
    val own = remember(lib, name) { lib.by(name) }
    val list = own + songs.orEmpty().filter { s -> own.none { it.key == s.key } }
    // la photo de l'artiste, sinon la pochette d'un de ses morceaux
    val video = own.map { env.g.repo.complete(it).video }.firstOrNull { it.isNotEmpty() } ?: ""
    val home = lib.homeOf(name)
    Paged(env, 1.15f, { m -> Hero(listOf(photo).filter { it.isNotEmpty() } + covers(video), name, listOf(home, if (own.isEmpty()) "" else count(own.size)).filter { it.isNotEmpty() }.joinToString(", "), m) }) { hero ->
        Tracks(env, lib, play, list, top = {
            Column {
            hero?.invoke()
            Column(Modifier.padding(horizontal = 14.dp)) {
                if (lib.genres.isNotEmpty()) {
                    Title("Son genre", small = true)
                    Hint(if (home.isEmpty()) "Choisis où ton PC rangera ses morceaux." else "Ses prochains téléchargements iront dans $home.", Modifier.padding(top = 2.dp, bottom = 8.dp))
                    GenrePick(lib, home.substringBefore('/')) { g -> env.act { env.g.repo.setHome(name, g) } }
                    // ses morceaux déjà là ne bougent que si on le demande
                    val rest = if (home.isEmpty()) 0 else lib.elsewhere(name, home.substringBefore('/')).size
                    if (rest > 0) {
                        Spacer(Modifier.height(10.dp))
                        MainButton(if (rest > 1) "Y déplacer aussi ses $rest morceaux" else "Y déplacer aussi son morceau") { env.fileArtist(name, home.substringBefore('/'), rest) }
                    }
                    Spacer(Modifier.height(16.dp))
                }
                val lists = if (home.isEmpty()) emptyList() else lib.listsOf(home.substringBefore('/'))
                if (lists.isNotEmpty()) {
                    Title("Playlists de ${home.substringBefore('/')}", small = true)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (p in lists) PlainButton(p.name, glyph = Glyph.LIST) { env.open(Screen.PlaylistPage(p.id)) }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                WholeArtist(env, lib, name)
                Releases(env, name)
                Title("Artistes proches", small = true)
                when {
                    near == null -> Hint("Recherche…", Modifier.padding(vertical = 8.dp))
                    near!!.isEmpty() -> Hint("Aucun artiste proche trouvé.", Modifier.padding(vertical = 8.dp))
                    else -> near!!.take(12).forEach { n ->
                        Row(Modifier.fillMaxWidth().clickable { env.open(Screen.Artist(n.name)) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(n.name, Modifier.weight(1f), color = Bone, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (n.fans > 0) Hint(fans(n.fans))
                        }
                        Line()
                    }
                }
                Spacer(Modifier.height(16.dp))
                Title(if (own.isEmpty()) "Sur YouTube Music" else "Tes morceaux, puis YouTube Music", small = true)
                if (songs == null) Hint("Recherche…", Modifier.padding(vertical = 8.dp))
                else if (list.isEmpty()) Hint("Rien trouvé. Vérifie le réseau.", Modifier.padding(vertical = 8.dp))
            }
            }
        }, extra = { WishTap(env, lib, it) })
    }
}

private fun fans(n: Long) = when {
    n >= 1_000_000 -> "%.1f M fans".format(n / 1_000_000.0)
    n >= 1_000 -> "${n / 1_000} k fans"
    else -> "$n fans"
}

// ---------- lecteur ----------

@Composable
fun PlayerScreen(env: Env, lib: Library, play: PlayState) {
    val item = play.current
    StayAwake(play.playing)
    if (item == null) {
        Column(Modifier.fillMaxSize()) {
            Header(env, "Lecture")
            Hint("Rien ne joue. Choisis un morceau.", Modifier.padding(14.dp))
        }
        return
    }
    val low = lying()
    Paged(env, 0.92f, { m ->
                Box(m.clickable { env.open(Screen.Card(item)) }) {
                    Hero(covers(env.g.repo.complete(item).video), item.title, if (play.loading) "Chargement…" else item.artist, Modifier.fillMaxSize(),
                        side = { FlameTap(lib.isLit(item), size = 52.dp) { env.flame(item) }; MoreTap(env, item) },
                        foot = if (low) null else ({ WaveBar(env, play, item, bpm = false) }))
                }
    }, action = { PlainButton("Selecta", glyph = Glyph.FLAME) { env.open(Screen.Selecta) } }) { hero ->
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                hero?.invoke()
                Column(Modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (low) WaveBar(env, play, item)
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        IconTap(Glyph.PREVIOUS, "Morceau précédent", size = 56.dp, icon = 30.dp) { env.link.previous() }
                        IconTap(if (play.playing) Glyph.PAUSE else Glyph.PLAY, if (play.playing) "Pause" else "Lecture", OnFlame, Flame, size = 72.dp, icon = 36.dp) { env.link.toggle() }
                        IconTap(Glyph.NEXT, "Morceau suivant", size = 56.dp, icon = 30.dp) { env.link.next() }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Title("File d'écoute", Modifier.weight(1f), small = true)
                        Hint("Elle se prolonge toute seule.")
                    }
                }
            }
            itemsIndexed(play.queue) { i, q ->
                TrackRow(env, q, lib.isLit(q), i == play.index, onOpen = { env.open(Screen.Card(q)) }, onPlay = { env.link.jump(i) }, onFlame = { env.flame(q) }, after = {
                    if (i != play.index) IconTap(Glyph.CLOSE, "Retirer de la file", Muted, icon = 18.dp) { env.link.remove(i) }
                    else Spacer(Modifier.size(44.dp))
                })
            }
        }
    }
}

// ---------- Google Drive ----------

@Composable
fun AccountScreen(env: Env) {
    val connected by env.g.auth.connected.collectAsStateWithLifecycle()
    val sync by env.g.syncer.status.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize()) {
        item { Header(env, "Google Drive") }
        item { UpdateCard(env) }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Tes bangers, tes playlists et ce que tu as écouté sont rangés dans TON Google Drive, dans un dossier caché réservé à Rustube. L'appli ne voit rien d'autre de ton Drive.",
                    color = Bone, fontSize = 15.sp,
                )
                if (!connected) {
                    MainButton("Connecter Google Drive", Modifier.fillMaxWidth()) { env.connect() }
                    Hint("Sans connexion, tout reste sur ce téléphone et partira à la première connexion.")
                } else {
                    val state = when {
                        sync.running -> "Synchronisation en cours…"
                        sync.denied -> "Reconnexion nécessaire."
                        sync.error.isNotEmpty() -> sync.error
                        sync.last > 0 -> "À jour. Dernière synchronisation : " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(sync.last))
                        else -> "Connecté. Pas encore synchronisé."
                    }
                    Text(state, color = if (sync.denied || sync.error.isNotEmpty()) Flame else Muted, fontSize = 15.sp)
                    if (sync.denied) MainButton("Reconnecter", Modifier.fillMaxWidth()) { env.connect() }
                    else MainButton("Synchroniser maintenant", Modifier.fillMaxWidth()) {
                        env.scope.launch { env.g.syncer.run(pull = true) }
                    }
                    PlainButton("Déconnecter ce téléphone", Modifier.fillMaxWidth()) {
                        env.scope.launch {
                            withContext(Dispatchers.IO) { env.g.auth.forget() }
                            env.g.syncer.disconnected()
                            env.note("Déconnecté. Rien n'est effacé, ni ici ni dans ton Drive.")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                val up by env.g.updater.state.collectAsStateWithLifecycle()
                Hint("Rustube ${env.g.updater.version}. " + if (up.checking) "Je regarde…" else if (up.found != null) "" else up.note)
                if (up.found == null) PlainButton("Chercher une mise à jour", Modifier.fillMaxWidth()) { env.g.updater.check(asked = true) }
                Hint("Nom de cet appareil : ${env.g.repo.device}")
                Hint("Rustube est un logiciel libre (GPL version 3). La musique vient de YouTube Music, lue grâce à NewPipe Extractor. Rien n'est téléchargé sur le téléphone.")
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}
