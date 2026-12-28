package com.rustube.app.ui

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.rustube.app.play.Media
import com.rustube.app.play.PlayState
import com.rustube.core.Durations
import com.rustube.core.Item
import kotlinx.coroutines.delay

/** La pochette d'un morceau, carrée ; un disque tant qu'on ne la connaît pas. */
@Composable
fun Cover(env: Env, item: Item, modifier: Modifier, big: Boolean = false, corner: Dp = 6.dp) {
    val video = env.g.repo.complete(item).video
    Box(modifier.clip(RoundedCornerShape(corner)).background(Slab), contentAlignment = Alignment.Center) {
        Icon(Glyph.DISC, Edge, if (big) 96.dp else 24.dp)
        if (video.isNotEmpty()) {
            // la grande image a une bande noire en haut et en bas : on la rogne
            AsyncImage(if (big) Media.cover(video) else Media.thumb(video), null, Modifier.fillMaxSize().scale(if (big) 1.34f else 1f), contentScale = ContentScale.Crop)
        }
    }
}

/** L'onde du morceau en cours, et les temps dessous. Un appui ou un glissement y saute. */
@Composable
fun WaveBar(env: Env, play: PlayState, item: Item, height: Dp = 72.dp) {
    var progress by remember { mutableStateOf(0L to 0L) }
    var dragging by remember(item.key) { mutableStateOf<Float?>(null) }
    val waves by env.g.waves.known.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        while (true) {
            progress = env.link.progress()
            delay(250)
        }
    }
    LaunchedEffect(item.key, play.playing) { env.g.waves.ask(item, make = play.playing) }
    val (pos, total) = progress
    val length by rememberUpdatedState(total)
    val at = dragging ?: if (total > 0) (pos.toFloat() / total).coerceIn(0f, 1f) else 0f
    fun go() {
        dragging?.let { if (length > 0) env.link.seek((it * length).toLong()) }
        dragging = null
    }
    Column {
        Wave(
            waves[item.key], at,
            Modifier.fillMaxWidth().height(height).semantics { contentDescription = "Avancer dans le morceau" }
                .pointerInput(item.key) { detectTapGestures { dragging = (it.x / size.width).coerceIn(0f, 1f); go() } }
                .pointerInput(item.key) {
                    detectHorizontalDragGestures(onDragEnd = { go() }, onDragCancel = { dragging = null }) { c, _ -> dragging = (c.position.x / size.width).coerceIn(0f, 1f) }
                },
        )
        Row(Modifier.fillMaxWidth()) {
            Hint(Durations.show(((dragging?.let { it * total }?.toLong() ?: pos) / 1000).coerceAtLeast(0L)).ifEmpty { "0:00" }, Modifier.weight(1f))
            Hint(if (total > 0) Durations.show(total / 1000) else item.duration)
        }
    }
}

/** Le dessin de l'onde ; un trait fin tant qu'elle n'est pas là. Ce qui est joué est rouge, les basses sont plus vives. */
@Composable
fun Wave(wave: ByteArray?, at: Float, modifier: Modifier) {
    Canvas(modifier) {
        val bar = 3.dp.toPx()
        val n = (size.width / bar).toInt().coerceAtLeast(1)
        val round = CornerRadius(bar / 3)
        for (i in 0 until n) {
            val played = (i + 0.5f) / n <= at
            fun line(level: Float, color: androidx.compose.ui.graphics.Color) {
                val h = (level * size.height).coerceAtLeast(2.dp.toPx())
                drawRoundRect(color, Offset(i * bar, (size.height - h) / 2), Size(bar * 0.68f, h), round)
            }
            if (wave == null || wave.size < 2) {
                line(0f, if (played) Flame else Edge)
                continue
            }
            val columns = wave.size / 2
            val from = i * columns / n
            val to = ((i + 1) * columns / n).coerceIn(from + 1, columns)
            fun level(k: Int) = (from until to).maxOf { wave[it * 2 + k].toInt() and 0xff } / 255f
            line(level(0), if (played) Flame.copy(alpha = 0.55f) else Edge)
            line(level(1), if (played) Flame else Muted)
        }
    }
}

/** Garde l'écran allumé tant que la musique joue sur cette page. */
@Composable
fun StayAwake(on: Boolean) {
    val window = (LocalContext.current as? Activity)?.window ?: return
    DisposableEffect(on) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}
