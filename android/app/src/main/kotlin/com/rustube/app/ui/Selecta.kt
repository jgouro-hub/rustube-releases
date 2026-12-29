package com.rustube.app.ui

import android.app.Activity
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rustube.app.play.PlayNotes
import com.rustube.app.play.PlayState
import com.rustube.core.Item
import com.rustube.core.Library
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Le mode Selecta, en plein écran : un morceau à la fois. On écoute, on touche la flamme pour en faire un banger, on range
 * dans une playlist d'un appui, on passe au suivant. L'écran reste allumé et les boutons ne s'effacent jamais.
 * La file se prolonge toute seule avec ce qui ressemble.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SelectaScreen(env: Env, lib: Library, play: PlayState) {
    val item = play.current
    StayAwake(true)
    HideBars()
    val quick by PlayNotes.quick.collectAsStateWithLifecycle()
    // le choix se retient ; hors de cette page, les morceaux se jouent en entier
    LaunchedEffect(Unit) { if (env.g.repo.quick) PlayNotes.quick.value = true }
    DisposableEffect(Unit) { onDispose { if (env.stack.lastOrNull() != Screen.Selecta) PlayNotes.quick.value = false } }
    if (item == null) {
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            Header(env, "Selecta")
            Hint("Lance un morceau, puis reviens ici pour trier à la chaîne.", Modifier.padding(14.dp))
        }
        return
    }
    val lit = lib.isLit(item)
    val genre = lib.genreOf(item)
    val outline = outline(env, item)
    // le morceau pour lequel on crée une playlist : il peut changer pendant qu'on écrit son nom
    var creating by remember { mutableStateOf<Item?>(null) }
    val full = env.g.repo.complete(item)

    /** Au suivant ; celui-ci ne reviendra plus dans « À trier ». */
    fun pass(it: Item) {
        env.act { env.g.repo.markHeard(it.key) }
        env.link.next()
    }

    val pace: @Composable () -> Unit = {
        Chip("Rapide", quick) {
            env.g.repo.quick = !quick
            PlayNotes.quick.value = !quick
            env.note(if (quick) "Morceaux en entier." else "Écoute rapide : 30 secondes autour du drop, puis le suivant.")
        }
    }
    val head: @Composable () -> Unit = {
        Header(env, "Selecta") {
            pace()
            Spacer(Modifier.width(10.dp))
            val left = play.queue.size - play.index - 1
            Hint(if (left > 0) "encore $left" else "la suite arrive", Modifier.padding(end = 8.dp))
            WishTap(env, lib, item)
        }
    }
    val cover: @Composable (Modifier) -> Unit = { m ->
        Swipe(env, item, m, onLeft = { pass(item) }, onRight = {
            if (!lib.isLit(item)) env.flame(item)
            pass(item)
        })
    }
    val words: @Composable (Boolean) -> Unit = { low ->
        Text(item.title.ifEmpty { "Sans titre" }, Modifier.fillMaxWidth().clickable { env.open(Screen.Card(item)) }, color = Bone, fontFamily = Sora, fontSize = 21.sp, lineHeight = 27.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(if (play.loading) "Chargement…" else item.artist, Modifier.fillMaxWidth(), color = Muted, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(if (low) 4.dp else 10.dp))
        WaveBar(env, play, item, if (low) 56.dp else 64.dp)
        Spacer(Modifier.height(if (low) 6.dp else 12.dp))
    }
    // celles de son genre d'abord, puis les playlists qui servent en ce moment d'abord ; l'ordre ne bouge pas sous le doigt
    val order = remember { lib.playlists.sortedByDescending { it.at }.map { it.id } }
    val chips: @Composable (Modifier, Boolean) -> Unit = { m, low ->
        val list: @Composable () -> Unit = {
            for (p in lib.playlists.sortedWith(compareBy({ genre.isEmpty() || it.dir.substringBefore('/') != genre }, { order.indexOf(it.id) }))) {
                val inside = p.tracks.any { it.key == item.key }
                Chip(p.name, inside) {
                    if (inside) env.act("Retiré de « ${p.name} ».") { env.g.repo.removeFromPlaylist(p.id, item.key) }
                    else env.act("Ajouté à « ${p.name} ».") { env.g.repo.addToPlaylist(p.id, full) }
                }
            }
            Chip("+ Playlist", false) { creating = full }
        }
        // couché, une seule ligne qui défile : la hauteur va à l'onde et aux boutons
        if (low) Row(m.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            list()
        }
        else FlowRow(m.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { list() }
    }
    val buttons: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconTap(Glyph.PREVIOUS, "Morceau précédent", Bone, size = 48.dp, icon = 30.dp) { env.link.previous() }
            IconTap(if (play.playing) Glyph.PAUSE else Glyph.PLAY, if (play.playing) "Pause" else "Lecture", Bone, Slab, size = 56.dp, icon = 28.dp) { env.link.toggle() }
            IconTap(if (lit) Glyph.FLAME else Glyph.FLAME_OFF, if (lit) "Retirer des bangers" else "Ajouter aux bangers", if (lit) OnFlame else Flame, if (lit) Flame else Slab, size = 76.dp, icon = 42.dp) { env.flame(item) }
            IconTap(Glyph.AHEAD, if (outline?.nextDrop(0f) != null) "Aller au prochain drop" else "Avancer de 30 secondes", Bone, Slab, size = 56.dp, icon = 28.dp) {
                val (pos, total) = env.link.progress()
                val drop = if (total > 0) outline?.nextDrop(pos.toFloat() / total) else null
                if (drop != null) env.link.seek((drop.from * total).toLong())
                else if (total > 0) env.link.seek((pos + 30_000).coerceAtMost(total - 1_000).coerceAtLeast(0))
            }
            IconTap(Glyph.NEXT, "Passer au suivant", Bone, size = 48.dp, icon = 30.dp) { pass(item) }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize()) {
                cover(Modifier.fillMaxHeight().weight(0.8f).padding(16.dp))
                Column(Modifier.weight(1f).fillMaxHeight().padding(end = 16.dp)) {
                    // les genres prennent la place du titre : la hauteur manque
                    if (lib.genres.isEmpty()) head()
                    else Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconTap(Glyph.BACK, "Retour", Bone) { env.back() }
                        pace()
                        Spacer(Modifier.width(8.dp))
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { GenreChips(env, lib, full) }
                        WishTap(env, lib, item)
                    }
                    Spacer(Modifier.weight(1f))
                    words(true)
                    chips(Modifier, true)
                    Spacer(Modifier.weight(1f))
                    buttons()
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                head()
                // la pochette prend la place qui reste : tout le reste tient toujours à l'écran
                cover(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp))
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
                    words(false)
                    if (lib.genres.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { GenreChips(env, lib, full) }
                        Spacer(Modifier.height(10.dp))
                    }
                    chips(Modifier.heightIn(max = 88.dp), false)
                    buttons()
                }
            }
        }
    }
    creating?.let { chosen -> NameDialog(lib, "Créer et ajouter", lib.genreOf(chosen), onClose = { creating = null }) { name, dir ->
        env.act("Playlist créée, « ${chosen.title} » ajouté.") { env.g.repo.addToPlaylist(env.g.repo.createPlaylist(name, dir), chosen) }
        creating = null
    }
    }
}

/** Cache l'heure et la barre du bas du téléphone ; un glissement depuis le bord les montre un instant. */
@Composable
private fun HideBars() {
    val window = (LocalContext.current as? Activity)?.window ?: return
    DisposableEffect(Unit) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** La pochette, qu'on jette : à gauche on passe, à droite il devient un banger et on passe. */
@Composable
private fun Swipe(env: Env, item: Item, modifier: Modifier, onLeft: () -> Unit, onRight: () -> Unit) {
    val scope = rememberCoroutineScope()
    val x = remember(item.key) { Animatable(0f) }
    val left by rememberUpdatedState(onLeft)
    val right by rememberUpdatedState(onRight)
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier.aspectRatio(1f)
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

/** Un petit choix qui s'allume d'un appui. `color` : celle d'un genre. */
@Composable
fun Chip(text: String, on: Boolean, color: Color? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier.heightIn(min = 40.dp).clip(shape).background(if (on) Bone else Slab).border(1.dp, if (on) Bone else Edge, shape).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (color != null) {
            Box(Modifier.size(9.dp).background(color, CircleShape))
            Spacer(Modifier.width(8.dp))
        } else if (on) {
            Icon(Glyph.CHECK, Crypt, 16.dp)
            Spacer(Modifier.width(6.dp))
        }
        Text(text, Modifier.widthIn(max = 220.dp), color = if (on) Crypt else Bone, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
