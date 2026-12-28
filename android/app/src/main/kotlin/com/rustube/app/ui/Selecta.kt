package com.rustube.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rustube.app.play.PlayState
import com.rustube.core.Item
import com.rustube.core.Library
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Le mode Selecta : un morceau à la fois, en grand. On écoute, on flamme, on range dans une playlist d'un appui, on passe
 * au suivant. La file se prolonge toute seule avec ce qui ressemble.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SelectaScreen(env: Env, lib: Library, play: PlayState) {
    val item = play.current
    StayAwake(play.playing)
    if (item == null) {
        Column(Modifier.fillMaxSize()) {
            Header(env, "Selecta")
            Hint("Lance un morceau, puis reviens ici pour trier à la chaîne.", Modifier.padding(14.dp))
        }
        return
    }
    val lit = lib.isLit(item)
    var creating by remember { mutableStateOf(false) }
    val full = env.g.repo.complete(item)

    /** Au suivant ; celui-ci ne reviendra plus dans « À trier ». */
    fun pass(it: Item) {
        env.act { env.g.repo.markHeard(it.key) }
        env.link.next()
    }

    Column(Modifier.fillMaxSize()) {
        Header(env, "Selecta") {
            val left = play.queue.size - play.index - 1
            Hint(if (left > 0) "encore $left" else "la suite arrive", Modifier.padding(end = 8.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Swipe(env, item, onLeft = { pass(item) }, onRight = {
                if (!lib.isLit(item)) env.flame(item)
                pass(item)
            })
            Spacer(Modifier.height(12.dp))
            Text(item.title.ifEmpty { "Sans titre" }, Modifier.fillMaxWidth().clickable { env.open(Screen.Card(item)) }, color = Bone, fontFamily = Anton, fontSize = 24.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (play.loading) "Chargement…" else item.artist, Modifier.fillMaxWidth(), color = Muted, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            WaveBar(env, play, item, 64.dp)
            Spacer(Modifier.height(12.dp))
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // les playlists qui servent en ce moment d'abord ; l'ordre ne bouge pas sous le doigt
                val order = remember { lib.playlists.sortedByDescending { it.at }.map { it.id } }
                val lists = lib.playlists.sortedBy { p -> order.indexOf(p.id).let { if (it < 0) -1 else it } }
                for (p in lists) {
                    val inside = p.tracks.any { it.key == item.key }
                    Chip(p.name, inside) {
                        if (inside) env.act("Retiré de « ${p.name} ».") { env.g.repo.removeFromPlaylist(p.id, item.key) }
                        else env.act("Ajouté à « ${p.name} ».") { env.g.repo.addToPlaylist(p.id, full) }
                    }
                }
                Chip("+ Playlist", false) { creating = true }
            }
            Spacer(Modifier.height(12.dp))
        }
        Row(Modifier.fillMaxWidth().background(Field).padding(horizontal = 12.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconTap(Glyph.PREVIOUS, "Morceau précédent", Muted, size = 48.dp) { env.link.previous() }
            IconTap(if (play.playing) Glyph.PAUSE else Glyph.PLAY, if (play.playing) "Pause" else "Lecture", Bone, Slab, size = 56.dp, icon = 28.dp) { env.link.toggle() }
            IconTap(if (lit) Glyph.FLAME else Glyph.FLAME_OFF, if (lit) "Retirer des bangers" else "Ajouter aux bangers", if (lit) OnFlame else Flame, if (lit) Flame else Slab, size = 76.dp, icon = 42.dp) { env.flame(item) }
            IconTap(Glyph.AHEAD, "Avancer de 30 secondes", Bone, Slab, size = 56.dp, icon = 28.dp) {
                val (pos, total) = env.link.progress()
                if (total > 0) env.link.seek((pos + 30_000).coerceAtMost(total - 1_000).coerceAtLeast(0))
            }
            IconTap(Glyph.NEXT, "Passer au suivant", Bone, size = 48.dp, icon = 30.dp) { pass(item) }
        }
    }
    if (creating) NameDialog("Nouvelle playlist", "Créer et ajouter", onClose = { creating = false }) { name ->
        env.act("Playlist créée, morceau ajouté.") { env.g.repo.addToPlaylist(env.g.repo.createPlaylist(name), full) }
        creating = false
    }
}

/** La pochette, qu'on jette : à gauche on passe, à droite on flamme et on passe. */
@Composable
private fun Swipe(env: Env, item: Item, onLeft: () -> Unit, onRight: () -> Unit) {
    val scope = rememberCoroutineScope()
    val x = remember(item.key) { Animatable(0f) }
    val left by rememberUpdatedState(onLeft)
    val right by rememberUpdatedState(onRight)
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.widthIn(max = 300.dp).fillMaxWidth(0.8f).aspectRatio(1f)
                .offset { IntOffset(x.value.roundToInt(), 0) }.rotate(x.value / 60f)
                .pointerInput(item.key) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val go = x.value
                            scope.launch {
                                if (abs(go) < size.width * 0.3f) x.animateTo(0f)
                                else {
                                    x.animateTo(if (go < 0) -size.width * 1.6f else size.width * 1.6f)
                                    if (go < 0) left() else right()
                                    // dernier de la file : la pochette revient
                                    x.snapTo(0f)
                                }
                            }
                        },
                        onDragCancel = { scope.launch { x.animateTo(0f) } },
                    ) { c, d -> c.consume(); scope.launch { x.snapTo(x.value + d) } }
                },
        ) {
            Cover(env, item, Modifier.fillMaxSize(), big = true, corner = 14.dp)
            if (abs(x.value) > 40f) {
                Row(Modifier.align(Alignment.TopCenter).padding(12.dp).clip(RoundedCornerShape(10.dp)).background(if (x.value > 0) Flame else Crypt).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (x.value > 0) Glyph.FLAME else Glyph.NEXT, OnFlame, 20.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(if (x.value > 0) "Banger" else "Suivant", color = OnFlame, fontSize = 16.sp)
                }
            }
        }
    }
}

/** Un petit choix qui s'allume d'un appui. */
@Composable
fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.heightIn(min = 40.dp).clip(shape).background(if (on) Bone else Slab).border(1.dp, if (on) Bone else Edge, shape).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (on) {
            Icon(Glyph.CHECK, Crypt, 16.dp)
            Spacer(Modifier.width(6.dp))
        }
        Text(text, Modifier.widthIn(max = 220.dp), color = if (on) Crypt else Bone, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
