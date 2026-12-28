package com.rustube.app.ui

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.sp
import com.rustube.core.Outline
import com.rustube.core.Part
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.mutableStateListOf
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

/** Le dessin d'un morceau s'il est connu, sans rien télécharger. */
@Composable
fun outline(env: Env, item: Item): Outline? {
    val all by env.g.waves.known.collectAsStateWithLifecycle()
    val o = all[item.key]
    val version by env.g.waves.version.collectAsStateWithLifecycle()
    LaunchedEffect(item.key, version) { if (o == null) env.g.waves.look(item) }
    return o
}

/** L'onde du morceau en cours, ses parties et les temps dessous. Un appui ou un glissement y saute ; un appui sur une partie va à son début. */
@Composable
fun WaveBar(env: Env, play: PlayState, item: Item, height: Dp = 72.dp) {
    var progress by remember { mutableStateOf(0L to 0L) }
    var dragging by remember(item.key) { mutableStateOf<Float?>(null) }
    val outline = outline(env, item)
    LaunchedEffect(Unit) {
        while (true) {
            progress = env.link.progress()
            delay(250)
        }
    }
    val (pos, total) = progress
    val length by rememberUpdatedState(total)
    val at = dragging ?: if (total > 0) (pos.toFloat() / total).coerceIn(0f, 1f) else 0f
    fun go() {
        dragging?.let { if (length > 0) env.link.seek((it * length).toLong()) }
        dragging = null
    }
    Column {
        Wave(
            outline, at,
            Modifier.fillMaxWidth().height(height).semantics { contentDescription = "Avancer dans le morceau" }
                .pointerInput(item.key) { detectTapGestures { dragging = (it.x / size.width).coerceIn(0f, 1f); go() } }
                .pointerInput(item.key) {
                    detectHorizontalDragGestures(onDragEnd = { go() }, onDragCancel = { dragging = null }) { c, _ -> dragging = (c.position.x / size.width).coerceIn(0f, 1f) }
                },
        )
        if (outline != null && outline.parts.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            PartStrip(outline, at) { if (length > 0) env.link.seek((it.from * length).toLong()) }
            Spacer(Modifier.height(4.dp))
        }
        Row(Modifier.fillMaxWidth()) {
            Hint(Durations.show(((dragging?.let { it * total }?.toLong() ?: pos) / 1000).coerceAtLeast(0L)).ifEmpty { "0:00" }, Modifier.weight(1f))
            if (outline != null && outline.bpm > 0) Hint("${outline.bpm.roundToInt()} BPM", Modifier.weight(1f))
            Hint(if (total > 0) Durations.show(total / 1000) else item.duration)
        }
    }
}

/** Les parties du morceau, à leur place sous l'onde ; leur nom quand il tient. */
@Composable
fun PartStrip(outline: Outline, at: Float, onPick: (Part) -> Unit) {
    Row(Modifier.fillMaxWidth().height(26.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (p in outline.parts) {
            val here = at >= p.from && at < p.to
            BoxWithConstraints(
                Modifier.weight((p.to - p.from).coerceAtLeast(0.004f)).fillMaxHeight().clip(RoundedCornerShape(4.dp))
                    .background(partColor(p.kind).copy(alpha = if (here) 1f else 0.42f)).clickable { onPick(p) }.semantics { contentDescription = p.kind.label },
                contentAlignment = Alignment.CenterStart,
            ) {
                val need = (p.kind.label.length * 6.6f + 8).dp
                if (maxWidth >= need) Text(p.kind.label, Modifier.padding(start = 5.dp), color = if (here && p.kind in PALE) Crypt else Bone, fontSize = 11.sp, maxLines = 1, softWrap = false)
            }
        }
    }
}

private val PALE = setOf(Part.Kind.GROOVE, Part.Kind.BUILD, Part.Kind.VERSE)

/** Les couleurs du PC. */
fun partColor(k: Part.Kind): Color = when (k) {
    Part.Kind.INTRO, Part.Kind.OUTRO -> Color(0xFF707076)
    Part.Kind.GROOVE -> Color(0xFFC8C0B4)
    Part.Kind.VERSE -> Color(0xFF96A08E)
    Part.Kind.BREAK -> Color(0xFF6288A8)
    Part.Kind.BREAKDOWN -> Color(0xFF46688C)
    Part.Kind.BUILD -> Color(0xFFE8AC4A)
    Part.Kind.DROP, Part.Kind.CHORUS -> Flame
}

/** Aigus, médiums, basses : du plus haut au plus bas. */
private val BANDS = listOf(0 to Color(0xFFAED8FF), 2 to Color(0xFFFFA838), 1 to Flame)

/**
 * L'onde en trois couleurs : basses rouges, médiums ambre, aigus bleu glacé. Un trait fin tant qu'elle n'est pas là.
 * Avant `at`, c'est joué : couleurs pleines ; après, elles sont assombries.
 */
@Composable
fun Wave(outline: Outline?, at: Float, modifier: Modifier, small: Boolean = false) {
    Canvas(modifier) {
        val bar = (if (small) 2.5.dp else 3.dp).toPx()
        val n = (size.width / bar).toInt().coerceAtLeast(1)
        val round = CornerRadius(bar / 3)
        for (i in 0 until n) {
            val dim = if ((i + 0.5f) / n <= at) 0f else if (small) 0.25f else 0.55f
            fun line(level: Float, color: Color) {
                val h = (level * size.height).coerceAtLeast(1.5.dp.toPx())
                drawRoundRect(lerp(color, Crypt, dim), Offset(i * bar, (size.height - h) / 2), Size(bar * 0.68f, h), round)
            }
            if (outline == null) {
                line(0f, if (dim == 0f) Flame else Edge)
                continue
            }
            val from = i * outline.columns / n
            val to = ((i + 1) * outline.columns / n).coerceIn(from + 1, outline.columns)
            for ((k, color) in BANDS) line((from until to).maxOf { outline.level(it, k) }, color)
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

/**
 * L'image en haut d'une page, sur toute la largeur et jusque sous l'heure du téléphone : elle donne le ton.
 * `images` : de la plus belle à la plus sûre ; on passe à la suivante quand une manque.
 */
@Composable
fun Hero(images: List<String>, title: String, under: String, ratio: Float = 1.15f, zoom: Float = 1f, onUnder: (() -> Unit)? = null) {
    val missing = remember(images) { mutableStateListOf<String>() }
    val image = images.firstOrNull { it !in missing }
    Box(Modifier.fillMaxWidth().aspectRatio(ratio).background(Slab)) {
        if (image != null) AsyncImage(image, null, Modifier.fillMaxSize().scale(zoom), contentScale = ContentScale.Crop, onError = { missing.add(image) })
        else Icon(Glyph.DISC, Edge, 96.dp, Modifier.align(Alignment.Center))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Crypt.copy(alpha = 0.55f), 0.25f to Color.Transparent, 0.5f to Color.Transparent, 1f to Crypt)))
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(title, color = Bone, fontFamily = Sora, fontSize = 27.sp, lineHeight = 34.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (under.isNotEmpty()) Text(under, (if (onUnder != null) Modifier.clickable(onClick = onUnder) else Modifier).padding(vertical = 4.dp), color = Bone.copy(alpha = 0.85f), fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** La flèche de retour posée sur l'image. */
@Composable
fun BackOver(env: Env, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        IconTap(Glyph.BACK, "Retour", Bone, Crypt.copy(alpha = 0.6f)) { env.back() }
        if (action != null) action()
    }
}
