package com.rustube.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rustube.app.play.PlayState
import com.rustube.core.Item
import com.rustube.core.Keys
import com.rustube.core.Library
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Ce que la bibliothèque garde quand on ouvre une fiche et qu'on revient. */
class ShelfMemory {
    var view by mutableStateOf(0)
    var filter by mutableStateOf("")
    /** Genre montré ; vide : tous. */
    var genre by mutableStateOf("")
    /** Ce que YouTube Music a trouvé pour `asked`. */
    var hits by mutableStateOf<List<Item>>(emptyList())
    var asked by mutableStateOf("")
    var busy by mutableStateOf(false)
    var failed by mutableStateOf(false)
}

/** La bibliothèque : tout ce qu'on a, par morceau, par artiste, ou seulement les bangers. */
@Composable
fun ShelfScreen(env: Env, lib: Library, play: PlayState) {
    val m = env.shelf
    val words = m.filter.split(' ').map(Keys::norm).filter { it.isNotEmpty() }
    fun fits(text: String) = Keys.norm(text).let { t -> words.all { it in t } }
    val genre = m.genre.takeIf { it in lib.genres } ?: ""
    val tracks = remember(lib, m.view, words, genre) {
        (if (m.view == 2) lib.flames else lib.all).filter { (genre.isEmpty() || lib.genreOf(it) == genre) && fits(it.artist + " " + it.title) }
    }
    // la même recherche sur YouTube Music, une fois la frappe posée
    val query = m.filter.trim()
    LaunchedEffect(query) {
        if (query.length < 2) { m.hits = emptyList(); m.asked = ""; m.busy = false; m.failed = false; return@LaunchedEffect }
        if (query == m.asked) return@LaunchedEffect
        m.busy = true
        m.failed = false
        delay(600)
        val found = withContext(Dispatchers.IO) { try { env.g.music.search(query).map { Item.of(it) } } catch (e: CancellationException) { throw e } catch (_: Exception) { null } }
        m.hits = found.orEmpty()
        m.failed = found == null
        m.asked = if (found == null) "" else query
        m.busy = false
    }
    val away = remember(m.hits, lib) { m.hits.filter { h -> lib.all.none { it.key == h.key } } }
    val beyond: LazyListScope.() -> Unit = {
        if (query.length >= 2 && m.view != 2) {
            item(key = "youtube") {
                Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 6.dp)) {
                    Title("Sur YouTube Music", small = true)
                    when {
                        m.busy -> Hint("Recherche…", Modifier.padding(top = 4.dp))
                        m.failed -> Hint("La recherche n'a pas abouti. Vérifie le réseau.", Modifier.padding(top = 4.dp))
                        away.isEmpty() -> Hint("Rien de plus que ce que tu as déjà.", Modifier.padding(top = 4.dp))
                    }
                }
            }
            itemsIndexed(away, key = { i, it -> "yt-$i-${it.key}" }) { i, item ->
                TrackRow(env, item, lib.isLit(item), item.key == play.current?.key, onOpen = { env.open(Screen.Card(item)) }, onPlay = { env.play(away, i) }, onFlame = { env.flame(item) }, extra = { WishTap(env, lib, item) })
            }
        }
    }
    val field: @Composable (Modifier) -> Unit = { mod ->
        OutlinedTextField(
            value = m.filter, onValueChange = { m.filter = it }, modifier = mod,
            singleLine = true, placeholder = { Text("Chercher chez toi et sur YouTube", color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Glyph.SEARCH, Muted, 20.dp) },
            trailingIcon = if (m.filter.isEmpty()) null else { { IconTap(Glyph.CLOSE, "Effacer la recherche", Muted, icon = 18.dp) { m.filter = "" } } },
        )
    }
    val views: @Composable () -> Unit = { listOf("Morceaux", "Artistes", "Bangers").forEachIndexed { i, name -> Chip(name, m.view == i) { m.view = i } } }
    val mix: @Composable () -> Unit = { if (m.view != 1 && tracks.isNotEmpty()) MainButton("Mélanger", glyph = Glyph.PLAY) { env.play(tracks.shuffled()) } }
    Column(Modifier.fillMaxSize()) {
        if (lying()) {
            // tout sur deux lignes : il reste de la place pour les morceaux
            Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Title("Bibliothèque")
                field(Modifier.weight(1f))
                mix()
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                views()
                if (lib.genres.isNotEmpty()) Box(Modifier.width(1.dp).height(26.dp).background(Edge))
                for (g in lib.genres) Chip(g, g == genre, genreColor(g)) { m.genre = if (g == genre) "" else g }
            }
            Spacer(Modifier.height(4.dp))
        } else {
            Header(env, "Bibliothèque") { mix() }
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { views() }
            if (lib.genres.isNotEmpty()) Spacer(Modifier.height(8.dp))
            GenreBar(lib, genre) { m.genre = it }
            field(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp))
        }
        val none = words.isEmpty() && genre.isEmpty()
        if (m.view == 1) {
            val artists = remember(lib, words, genre) { lib.artists.filter { a -> (genre.isEmpty() || a.tracks.any { lib.genreOf(it) == genre }) && fits(a.name) } }
            if (artists.isEmpty()) Empty(none)
            val across = if (lying()) 2 else 1
            LazyColumn(Modifier.fillMaxSize()) {
                items(artists.chunked(across), key = { it.first().key }) { pair ->
                    Row {
                        for (a in pair) Row(Modifier.weight(1f).clickable { env.open(Screen.Artist(a.name)) }.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Face(env, a.tracks.firstOrNull { env.g.repo.complete(it).video.isNotEmpty() } ?: a.tracks.first(), Modifier.size(52.dp), corner = 26.dp, artist = a.name)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(a.name, color = Bone, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(listOf(lib.homeOf(a.name).substringBefore('/'), count(a.tracks.size)).filter { it.isNotEmpty() }.joinToString(", "), color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        repeat(across - pair.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                beyond()
            }
        } else {
            if (tracks.isEmpty()) Empty(none)
            Tracks(env, lib, play, tracks, more = beyond)
        }
    }
}

@Composable
private fun Empty(all: Boolean) = Hint(
    if (all) "Rien ici pour l'instant. Ce que tu télécharges sur ton PC, mets en banger ou ranges dans une playlist arrive ici." else "Rien ne correspond chez toi.",
    Modifier.padding(14.dp),
)
