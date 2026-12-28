package com.rustube.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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

/** Les genres sur une ligne qui défile ; celui qu'on rechoisit s'éteint. Rien tant que le PC n'en a pas envoyé. */
@Composable
fun GenreBar(lib: Library, chosen: String, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    if (lib.genres.isEmpty()) return
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (g in lib.genres) Chip(g, g == chosen) { onPick(if (g == chosen) "" else g) }
    }
}

/** Les genres à choisir, sur autant de lignes qu'il faut. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GenrePick(lib: Library, chosen: String, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (g in lib.genres) Chip(g, g == chosen) { onPick(g) }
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
        Tracks(env, lib, play, lib.wishes, extra = { WishTap(env, lib, it) })
    }
}
