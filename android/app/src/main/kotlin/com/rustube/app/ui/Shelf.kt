package com.rustube.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.rustube.core.Keys
import com.rustube.core.Library

/** Ce que la bibliothèque garde quand on ouvre une fiche et qu'on revient. */
class ShelfMemory {
    var view by mutableStateOf(0)
    var filter by mutableStateOf("")
}

/** La bibliothèque : tout ce qu'on a, par morceau, par artiste, ou seulement les bangers. */
@Composable
fun ShelfScreen(env: Env, lib: Library, play: PlayState) {
    val m = env.shelf
    val word = Keys.norm(m.filter)
    val tracks = remember(lib, m.view, word) {
        (if (m.view == 2) lib.flames else lib.all).filter { word.isEmpty() || word in Keys.norm(it.artist + it.title) }
    }
    Column(Modifier.fillMaxSize()) {
        Header(env, "Bibliothèque") { if (m.view != 1 && tracks.isNotEmpty()) MainButton("Mélanger", glyph = Glyph.PLAY) { env.play(tracks.shuffled()) } }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Morceaux", "Artistes", "Bangers").forEachIndexed { i, name -> Chip(name, m.view == i) { m.view = i } }
        }
        OutlinedTextField(
            value = m.filter, onValueChange = { m.filter = it }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            singleLine = true, placeholder = { Text("Filtrer", color = Muted) },
            trailingIcon = if (m.filter.isEmpty()) null else { { IconTap(Glyph.CLOSE, "Effacer le filtre", Muted, icon = 18.dp) { m.filter = "" } } },
        )
        if (m.view == 1) {
            val artists = remember(lib, word) { lib.artists.filter { word.isEmpty() || word in Keys.norm(it.name) } }
            if (artists.isEmpty()) Empty(word)
            LazyColumn(Modifier.fillMaxSize()) {
                items(artists, key = { it.key }) { a ->
                    Row(Modifier.fillMaxWidth().clickable { env.open(Screen.Artist(a.name)) }.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(env, a.tracks.firstOrNull { env.g.repo.complete(it).video.isNotEmpty() } ?: a.tracks.first(), Modifier.size(52.dp), corner = 26.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.name, color = Bone, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(count(a.tracks.size), color = Muted, fontSize = 13.sp)
                        }
                    }
                }
            }
        } else {
            if (tracks.isEmpty()) Empty(word)
            Tracks(env, lib, play, tracks)
        }
    }
}

@Composable
private fun Empty(word: String) = Hint(
    if (word.isEmpty()) "Rien ici pour l'instant. Ce que tu télécharges sur ton PC, flammes ou ranges dans une playlist arrive ici." else "Rien ne correspond.",
    Modifier.padding(14.dp),
)
