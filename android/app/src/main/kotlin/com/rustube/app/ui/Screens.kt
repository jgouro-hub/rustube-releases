package com.rustube.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.ImeAction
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
import com.rustube.core.Neighbor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** Une liste de morceaux : la ligne ouvre la fiche, le bouton joue la liste à partir de là. */
@Composable
fun Tracks(env: Env, lib: Library, play: PlayState, items: List<Item>, modifier: Modifier = Modifier, top: (@Composable () -> Unit)? = null, extra: (@Composable (Item) -> Unit)? = null) {
    val now = play.current?.key
    LazyColumn(modifier.fillMaxSize()) {
        if (top != null) item { top() }
        itemsIndexed(items) { i, item ->
            TrackRow(
                env, item, lib.isLit(item), item.key == now,
                onOpen = { env.open(Screen.Card(item)) },
                onPlay = { env.play(items, i) },
                onFlame = { env.flame(item) },
                extra = { extra?.invoke(item) },
            )
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

// ---------- accueil ----------

@Composable
fun HomeScreen(env: Env, lib: Library, play: PlayState) {
    val connected by env.g.auth.connected.collectAsStateWithLifecycle()
    val sync by env.g.syncer.status.collectAsStateWithLifecycle()
    val sort = remember(lib) { lib.toSort(System.currentTimeMillis()) }
    Tracks(env, lib, play, sort, top = {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.skull), null, Modifier.size(44.dp))
                Spacer(Modifier.width(8.dp))
                Title("RUSTUBE", Modifier.weight(1f))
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
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Title("À trier", Modifier.weight(1f), small = true)
                if (sort.isNotEmpty()) MainButton("Selecta", glyph = Glyph.FLAME) { env.play(sort); env.open(Screen.Selecta) }
            }
            if (sort.isEmpty()) {
                Hint(
                    if (connected) "Rien à trier. Les morceaux téléchargés sur ton PC ces 30 derniers jours arrivent ici. Tu peux aussi chercher un son."
                    else "Rien à trier pour l'instant. Cherche un son et flamme ce qui te plaît.",
                    Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }, extra = { item ->
        IconTap(Glyph.CHECK, "Marquer comme écouté", Muted) { env.act { env.g.repo.markHeard(item.key) } }
    })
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

// ---------- recherche ----------

@Composable
fun SearchScreen(env: Env, lib: Library, play: PlayState) {
    val s = env.search
    fun run() {
        val q = s.query.trim()
        if (q.isEmpty() || s.busy) return
        s.busy = true
        s.note = ""
        env.scope.launch {
            try {
                s.hits = withContext(Dispatchers.IO) { env.g.music.search(q) }.map { Item.of(it) }
                s.asked = q
                if (s.hits.isEmpty()) s.note = "Rien trouvé pour « $q »."
            } catch (e: Exception) {
                s.note = "La recherche n'a pas abouti. Vérifie le réseau."
            }
            s.busy = false
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = s.query,
                onValueChange = { s.query = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("Titre ou artiste", color = Muted) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { run() }),
            )
            Spacer(Modifier.width(6.dp))
            IconTap(Glyph.SEARCH, "Chercher", OnFlame, Flame, size = 50.dp) { run() }
        }
        if (s.busy) Hint("Recherche…", Modifier.padding(14.dp))
        if (s.note.isNotEmpty()) Hint(s.note, Modifier.padding(14.dp))
        Tracks(env, lib, play, s.hits)
    }
}

// ---------- Bangers ----------

@Composable
fun BangerzScreen(env: Env, lib: Library, play: PlayState) {
    Column(Modifier.fillMaxSize()) {
        Header(env, "Bangers") { if (lib.flames.isNotEmpty()) MainButton("Écouter", glyph = Glyph.PLAY) { env.play(lib.flames) } }
        if (lib.flames.isEmpty()) Hint("Aucune flamme pour l'instant. Écoute, et flamme ce qui te plaît.", Modifier.padding(14.dp))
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
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(lib.playlists) { _, p ->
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
    if (creating) NameDialog("Nouvelle playlist", "Créer", onClose = { creating = false }) { name ->
        env.act("Playlist créée.") { env.g.repo.createPlaylist(name).isNotEmpty() }
        creating = false
    }
}

internal fun count(n: Int) = when (n) {
    0 -> "vide"
    1 -> "1 morceau"
    else -> "$n morceaux"
}

@Composable
fun NameDialog(title: String, verb: String, onClose: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title, color = Bone) },
        text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, placeholder = { Text("Son nom", color = Muted) }) },
        confirmButton = { MainButton(verb) { onDone(name) } },
        dismissButton = { PlainButton("Annuler") { onClose() } },
        containerColor = Slab,
    )
}

@Composable
fun PlaylistScreen(env: Env, lib: Library, play: PlayState, id: String) {
    val p = lib.playlists.firstOrNull { it.id == id }
    Column(Modifier.fillMaxSize()) {
        Header(env, p?.name ?: "Playlist") { if (p != null && p.tracks.isNotEmpty()) MainButton("Écouter", glyph = Glyph.PLAY) { env.play(p.tracks) } }
        if (p == null) {
            Hint("Cette playlist n'existe plus.", Modifier.padding(14.dp))
        } else {
            if (p.tracks.isEmpty()) Hint("Cette playlist est vide. Ajoute des morceaux depuis leur fiche.", Modifier.padding(14.dp))
            Tracks(env, lib, play, p.tracks, extra = { item ->
                IconTap(Glyph.CLOSE, "Retirer de la playlist", Muted, icon = 18.dp) { env.act("Retiré de « ${p.name} ».") { env.g.repo.removeFromPlaylist(p.id, item.key) } }
            })
        }
    }
}

// ---------- fiche d'un morceau ----------

@Composable
fun CardScreen(env: Env, lib: Library, play: PlayState, item: Item) {
    val full = remember(item, lib) { env.g.repo.complete(item) }
    var picking by remember { mutableStateOf(false) }
    val lit = lib.isLit(item)
    val heard = lib.isHeard(item)
    val inLists = remember(item, lib) { lib.listsWith(item.key) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header(env, "Morceau")
        run {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Slab), contentAlignment = Alignment.Center) {
                    Icon(Glyph.DISC, Edge, 72.dp)
                    if (full.video.isNotEmpty()) AsyncImage(model = Media.cover(full.video), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                Spacer(Modifier.height(10.dp))
                // l'onde se connaît dès la première écoute
                val waves by env.g.waves.known.collectAsStateWithLifecycle()
                LaunchedEffect(item.key) { if (play.current?.key != item.key) env.g.waves.ask(full, make = false) }
                if (play.current?.key == item.key) WaveBar(env, play, item, 48.dp) else waves[item.key]?.let { Wave(it, 0f, Modifier.fillMaxWidth().height(48.dp)) }
                Spacer(Modifier.height(10.dp))
                Text(item.title.ifEmpty { "Sans titre" }, color = Bone, fontFamily = Anton, fontSize = 26.sp)
                if (item.artist.isNotEmpty()) {
                    Text(item.artist, Modifier.clickable { env.open(Screen.Artist(com.rustube.core.Keys.splitArtists(item.artist).firstOrNull() ?: item.artist)) }.padding(vertical = 6.dp), color = Muted, fontSize = 17.sp)
                }
                if (item.duration.isNotEmpty()) Hint(item.duration)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    MainButton("Écouter", Modifier.weight(1f), Glyph.PLAY) { env.play(listOf(item)) }
                    PlainButton(if (lit) "Flammé" else "Flammer", Modifier.weight(1f), if (lit) Glyph.FLAME else Glyph.FLAME_OFF, on = lit) { env.flame(item) }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PlainButton("Lire ensuite", Modifier.weight(1f)) { env.link.playNext(full); env.note("Il passera juste après.") }
                    PlainButton("À la file", Modifier.weight(1f)) { env.link.enqueue(full); env.note("Ajouté à la fin de la file.") }
                }
                Spacer(Modifier.height(10.dp))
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
    if (picking) PlaylistPicker(env, lib, full) { picking = false }
}

/** Choisir la playlist où ranger un morceau, ou en créer une. */
@Composable
private fun PlaylistPicker(env: Env, lib: Library, track: Item, onClose: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Slab,
        title = { Text("Ajouter à…", color = Bone) },
        text = {
            LazyColumn {
                itemsIndexed(lib.playlists) { _, p ->
                    Text(p.name, Modifier.fillMaxWidth().clickable {
                        env.act("Ajouté à « ${p.name} ».") { env.g.repo.addToPlaylist(p.id, track) }
                        onClose()
                    }.padding(vertical = 12.dp), color = Bone, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Line()
                }
                item {
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, placeholder = { Text("Nouvelle playlist", color = Muted) })
                }
            }
        },
        confirmButton = {
            if (name.isNotBlank()) MainButton("Créer et ajouter") {
                val wanted = name
                env.act("Playlist créée, morceau ajouté.") {
                    val id = env.g.repo.createPlaylist(wanted)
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
    var songs by remember(name) { mutableStateOf<List<Item>?>(null) }
    LaunchedEffect(name) {
        launch {
            near = withContext(Dispatchers.IO) {
                try { env.g.deezer.find(name)?.let { env.g.deezer.related(it.id) } ?: emptyList() } catch (_: Exception) { emptyList() }
            }
        }
        songs = withContext(Dispatchers.IO) {
            try { env.g.music.search(name).map { Item.of(it) } } catch (_: Exception) { emptyList() }
        }
    }
    val own = remember(lib, name) { lib.by(name) }
    val list = own + songs.orEmpty().filter { s -> own.none { it.key == s.key } }
    Column(Modifier.fillMaxSize()) {
        Header(env, name)
        Tracks(env, lib, play, list, top = {
            Column(Modifier.padding(horizontal = 14.dp)) {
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
        })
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
    Column(Modifier.fillMaxSize()) {
        Header(env, "Lecture") {
            if (item != null) {
                IconTap(Glyph.FULL, "Plein écran") { env.open(Screen.Full) }
                PlainButton("Selecta", glyph = Glyph.FLAME) { env.open(Screen.Selecta) }
            }
        }
        if (item == null) {
            Hint("Rien ne joue. Choisis un morceau.", Modifier.padding(14.dp))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Cover(env, item, Modifier.fillMaxWidth(0.72f).aspectRatio(1f).clickable { env.open(Screen.Card(item)) }, big = true, corner = 14.dp)
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { env.open(Screen.Card(item)) }) {
                            Text(item.title, color = Bone, fontFamily = Anton, fontSize = 24.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(if (play.loading) "Chargement…" else item.artist, color = Muted, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        FlameTap(lib.isLit(item), size = 56.dp) { env.flame(item) }
                    }
                    Spacer(Modifier.height(8.dp))
                    WaveBar(env, play, item)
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
                Row(Modifier.fillMaxWidth().clickable { env.link.jump(i) }.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(env, q, Modifier.size(40.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(q.title, color = if (i == play.index) Flame else Bone, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(q.artist, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FlameTap(lib.isLit(q)) { env.flame(q) }
                    if (i != play.index) IconTap(Glyph.CLOSE, "Retirer de la file", Muted, icon = 18.dp) { env.link.remove(i) }
                    else Spacer(Modifier.size(44.dp))
                }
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
