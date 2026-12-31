package com.rustube.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextOverflow
import com.rustube.core.Genres
import com.rustube.core.Keys
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rustube.app.play.PlayFailed
import com.rustube.app.play.PlayState
import com.rustube.core.Item
import com.rustube.core.Library
import com.rustube.core.Refused
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** La bibliothèque sous les yeux : les lignes de morceaux y lisent leur genre. */
val LocalLibrary = compositionLocalOf { Library.EMPTY }

/** La couleur d'un genre, la même que sur le PC. */
@Composable
fun genreColor(name: String): Color? {
    val lib = LocalLibrary.current
    val places = remember(lib.genres) { Genres.places(lib.genres) }
    return places[name]?.let { Color(Genres.COLORS[it]) }
}

/** Le genre d'un morceau : un point de sa couleur, et son nom. */
@Composable
fun GenreTag(item: Item, modifier: Modifier = Modifier) {
    val name = LocalLibrary.current.genreOf(item)
    val color = genreColor(name) ?: return
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).background(color, CircleShape))
        Spacer(Modifier.width(5.dp))
        Text(name, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Range un morceau : le PC déplacera son fichier, ou le téléchargera là s'il ne l'a pas. */
fun Env.fileAway(lib: Library, item: Item, genre: String) {
    if (lib.genreOf(item) == genre && (lib.isHad(item) || lib.isWished(item))) return
    if (lib.isHad(item)) act("Rangé dans $genre. Ton PC déplacera le fichier.") { g.repo.move(item.key, genre) }
    else wish(lib, item, genre)
}

/** Range tout un artiste, maintenant et pour la suite. */
fun Env.fileArtist(artist: String, genre: String, count: Int) =
    act(if (count > 1) "$artist va dans $genre. Ton PC déplacera $count morceaux." else "$artist va dans $genre. Ton PC déplacera son morceau.") {
        g.repo.setHome(artist, genre)
        g.repo.moveArtist(artist, genre)
    }

/** Les genres où ranger ce morceau, le sien allumé ; après un choix, de quoi emmener le reste de son artiste. À poser dans une ligne. */
@Composable
fun GenreChips(env: Env, lib: Library, item: Item) {
    val now = lib.genreOf(item)
    var chosen by remember(item.key) { mutableStateOf("") }
    val artist = Keys.splitArtists(item.artist).firstOrNull() ?: ""
    val rest = if (chosen.isEmpty() || chosen != now) 0 else lib.elsewhere(artist, chosen).size
    if (rest > 0) MainButton("$artist aussi ($rest)") { env.fileArtist(artist, chosen, rest) }
    for (g in lib.genres) Chip(g, g == now, genreColor(g)) { env.fileAway(lib, item, g); chosen = if (lib.isHad(item)) g else "" }
}

/** Sur l'accueil : une tuile par genre. */
@Composable
fun GenreTiles(env: Env, lib: Library) {
    if (lib.genres.isEmpty()) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (g in lib.genres) {
            val color = genreColor(g) ?: Muted
            Row(Modifier.width(158.dp).height(66.dp).clip(RoundedCornerShape(12.dp)).background(Slab).clickable { env.open(Screen.Genre(g)) }) {
                Box(Modifier.width(4.dp).fillMaxHeight().background(color))
                Column(Modifier.fillMaxHeight().padding(horizontal = 12.dp), verticalArrangement = Arrangement.Center) {
                    Text(g, color = Bone, fontFamily = Sora, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(count(lib.inGenre(g).size), color = Muted, fontSize = 13.sp)
                }
            }
        }
    }
}

/** La page d'un genre : ses artistes, ses playlists, puis ses morceaux. */
@Composable
fun GenreScreen(env: Env, lib: Library, play: PlayState, name: String) {
    val songs = lib.inGenre(name)
    val artists = remember(lib, name) {
        songs.groupBy { Keys.norm(Keys.splitArtists(it.artist).firstOrNull() ?: "") }.filterKeys { it.isNotEmpty() }.values.sortedByDescending { it.size }.map { Keys.splitArtists(it.first().artist).first() to it }
    }
    val lists = lib.listsOf(name)
    val sort = remember(lib, name) { lib.toSort(System.currentTimeMillis()).filter { lib.genreOf(it) == name } }
    val video = songs.map { env.g.repo.complete(it).video }.firstOrNull { it.isNotEmpty() } ?: ""
    val color = genreColor(name) ?: Muted
    Paged(env, 1.5f, { m ->
        Box(m) {
            Hero(covers(video), name, listOf(if (artists.size == 1) "1 artiste" else "${artists.size} artistes", count(songs.size)).joinToString(", "), Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(color.copy(alpha = 0.16f)))
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(color))
        }
    }) { hero ->
        Tracks(env, lib, play, songs, top = {
            Column {
                hero?.invoke()
                if (songs.isEmpty()) Hint("Rien ici pour l'instant. Range un morceau dans $name depuis Selecta ou depuis sa fiche.", Modifier.padding(14.dp))
                else Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MainButton("Mélanger", Modifier.weight(1f), Glyph.PLAY) { env.play(songs.shuffled()) }
                    PlainButton(if (sort.isEmpty()) "Selecta" else "À trier (${sort.size})", Modifier.weight(1f), Glyph.FLAME) { env.play(sort.ifEmpty { songs.shuffled() }); env.open(Screen.Selecta) }
                }
                if (artists.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 4.dp)) {
                    for ((a, l) in artists.take(30)) Column(Modifier.width(82.dp).clip(RoundedCornerShape(10.dp)).clickable { env.open(Screen.Artist(a)) }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Face(env, l.firstOrNull { env.g.repo.complete(it).video.isNotEmpty() } ?: l.first(), Modifier.size(56.dp), corner = 28.dp)
                        Spacer(Modifier.height(4.dp))
                        Text(a, color = Bone, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (lists.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (p in lists) PlainButton(p.name, glyph = Glyph.LIST) { env.open(Screen.PlaylistPage(p.id)) }
                }
            }
        })
    }
}

/** Les genres sur une ligne qui défile ; celui qu'on rechoisit s'éteint. Rien tant que le PC n'en a pas envoyé. */
@Composable
fun GenreBar(lib: Library, chosen: String, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    if (lib.genres.isEmpty()) return
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (g in lib.genres) Chip(g, g == chosen, genreColor(g)) { onPick(if (g == chosen) "" else g) }
    }
}

/** Les playlists d'un genre, et d'aucun autre. */
fun Library.listsOf(genre: String) = if (genre.isEmpty()) playlists else playlists.filter { it.dir.substringBefore('/') == genre }

/** Celles qui n'ont pas de genre : toujours proposées, sinon on ne les retrouverait nulle part. */
fun Library.looseLists() = playlists.filter { it.dir.substringBefore('/') !in genres }

/** Les genres à choisir, sur autant de lignes qu'il faut. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GenrePick(lib: Library, chosen: String, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (g in lib.genres) Chip(g, g == chosen, genreColor(g)) { onPick(g) }
    }
}

/** Met un morceau dans la file de téléchargement du PC. `dir` vide : dans le genre de son artiste. */
fun Env.wish(lib: Library, item: Item, dir: String = "") {
    val where = dir.ifEmpty { lib.homeOf(item.artist) }
    act(if (where.isEmpty()) "Ajouté. Ton PC le téléchargera." else "Ajouté. Ton PC le rangera dans $where.") {
        val video = withContext(Dispatchers.IO) {
            try { g.locator.video(item) } catch (e: PlayFailed) { throw Refused(e.message ?: "Ce morceau est introuvable.") }
        }
        g.repo.wish(item.copy(video = video), dir)
    }
}

/** D'un appui : dans la file du PC ; un autre appui l'en retire. Rien pour ce que le PC a déjà. */
@Composable
fun WishTap(env: Env, lib: Library, item: Item) {
    if (lib.isHad(item)) return
    val on = lib.isWished(item)
    var picking by remember(item.key) { mutableStateOf(false) }
    IconTap(if (on) Glyph.WAITING else Glyph.DOWN, if (on) "Retirer de la file de téléchargement" else "Télécharger sur le PC", if (on) Flame else Muted) {
        if (on) env.act("Retiré de la file.") { env.g.repo.unwish(item.key) }
        else if (lib.genres.isEmpty() || lib.homeOf(item.artist).isNotEmpty()) env.wish(lib, item)
        else picking = true
    }
    if (picking) WishDialog(env, lib, item) { picking = false }
}

/** Dans quel genre le PC doit ranger ce morceau. */
@Composable
fun WishDialog(env: Env, lib: Library, item: Item, onClose: () -> Unit) {
    val home = lib.homeOf(item.artist)
    var dir by remember { mutableStateOf(home.substringBefore('/')) }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Slab,
        title = { Text("Télécharger sur le PC", color = Bone) },
        text = {
            Column {
                Hint(if (home.isEmpty()) "Dans quel genre ? Les prochains sons de cet artiste iront au même endroit." else "Cet artiste va dans $home.")
                Spacer(Modifier.height(12.dp))
                GenrePick(lib, dir) { dir = it }
            }
        },
        confirmButton = {
            MainButton("Ajouter à la file") {
                // le genre de l'artiste : le PC suit aussi son sous-dossier
                env.wish(lib, item, if (dir == home.substringBefore('/')) "" else dir)
                onClose()
            }
        },
        dismissButton = { PlainButton("Annuler") { onClose() } },
    )
}

/** Sur l'accueil : ce qui attend le PC. */
@Composable
fun WaitingCard(env: Env, lib: Library) {
    val n = lib.wishes.size
    if (n == 0) return
    Row(
        Modifier.padding(horizontal = 14.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Slab).clickable { env.open(Screen.Waiting) }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Glyph.DOWN, Flame, 22.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("File de téléchargement", color = Bone, fontSize = 16.sp)
            Hint(if (n == 1) "1 morceau attend ton PC" else "$n morceaux attendent ton PC")
        }
    }
}

/** La file de téléchargement du PC. */
@Composable
fun WaitingScreen(env: Env, lib: Library, play: PlayState) {
    Column(Modifier.fillMaxSize()) {
        Header(env, "File de téléchargement")
        Hint(if (lib.wishes.isEmpty()) "Rien en attente. La flèche à côté d'un morceau l'ajoute ici." else "Ton PC les télécharge dès que Rustube y est ouvert.", Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
        Tracks(env, lib, play, lib.wishes, compact = true, extra = { WishTap(env, lib, it) })
    }
}
