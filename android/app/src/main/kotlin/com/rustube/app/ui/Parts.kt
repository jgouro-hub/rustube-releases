package com.rustube.app.ui

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import kotlin.math.abs
import kotlin.math.sin
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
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
import com.rustube.core.Keys
import kotlinx.coroutines.delay

/** La pochette d'un morceau, carrée ; un disque tant qu'on ne la connaît pas. */
@Composable
fun Cover(env: Env, item: Item, modifier: Modifier, big: Boolean = false, corner: Dp = 3.dp) {
    val video = env.g.repo.complete(item).video
    Box(modifier.clip(RoundedCornerShape(corner)).background(Slab), contentAlignment = Alignment.Center) {
        Icon(Glyph.DISC, Edge, if (big) 96.dp else 24.dp)
        if (video.isNotEmpty()) {
            // la grande image a une bande noire en haut et en bas : on la rogne
            AsyncImage(if (big) Media.cover(video) else Media.thumb(video), null, Modifier.fillMaxSize().scale(if (big) 1.34f else 1f), contentScale = ContentScale.Crop)
        }
    }
}

/** Le carré d'un morceau dans une liste : la photo de son artiste, sinon sa pochette. */
@Composable
fun Face(env: Env, item: Item, modifier: Modifier, corner: Dp = 3.dp, artist: String = Keys.splitArtists(item.artist).firstOrNull() ?: "") {
    val all by env.g.faces.known.collectAsStateWithLifecycle()
    val photo = all[Keys.norm(artist)]
    // une ligne qui ne fait que passer pendant qu'on défile ne demande rien
    LaunchedEffect(artist, photo == null) { if (photo == null) { delay(200); env.g.faces.look(artist) } }
    if (photo == null) return Cover(env, item, modifier, corner = corner)
    Box(modifier.clip(RoundedCornerShape(corner)).background(Slab), contentAlignment = Alignment.Center) {
        Icon(Glyph.DISC, Edge, 24.dp)
        AsyncImage(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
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

/** Le téléphone est couché. */
@Composable
fun lying(): Boolean = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }

/** L'onde du morceau en cours, ses parties et les temps dessous. Un appui ou un glissement y saute ; un appui sur une partie va à son début. */
@Composable
fun WaveBar(env: Env, play: PlayState, item: Item, height: Dp = 72.dp, bpm: Boolean = true) {
    var progress by remember { mutableStateOf(0L to 0L) }
    var dragging by remember(item.key) { mutableStateOf<Float?>(null) }
    // la tête de lecture à l'écran, et le souffle de l'onde
    var head by remember(item.key) { mutableStateOf(-1f) }
    var breath by remember { mutableStateOf(0f) }
    val outline = outline(env, item)
    LaunchedEffect(item.key, play.playing) {
        var n = 0
        while (true) {
            progress = env.link.progress()
            val (pos, total) = progress
            val to = dragging ?: if (total > 0) (pos.toFloat() / total).coerceIn(0f, 1f) else 0f
            // elle glisse vers l'endroit choisi au lieu d'y sauter ; sous le doigt, elle colle
            head = if (head < 0f || dragging != null || abs(to - head) < 0.003f) to else head + (to - head) * 0.4f
            breath = if (play.playing) 0.5f + 0.5f * sin(n++ * 0.08f) else breath * 0.8f
            delay(if (play.playing || abs(to - head) > 0.001f || breath > 0.01f) 33 else 250)
        }
    }
    val length by rememberUpdatedState(progress.second)
    val drawn by rememberUpdatedState(outline)
    fun go() {
        dragging?.let { if (length > 0) env.link.seek((it * length).toLong()) }
        dragging = null
    }
    val second by remember { derivedStateOf { ((dragging?.let { it * progress.second }?.toLong() ?: progress.first) / 1000).coerceAtLeast(0L) } }
    val whole by remember { derivedStateOf { progress.second / 1000 } }
    val here by remember(outline) { derivedStateOf { outline?.parts?.indexOfFirst { head >= it.from && head < it.to } ?: -1 } }
    Column {
        Box {
            Wave(
                outline,
                Modifier.fillMaxWidth().height(height).semantics { contentDescription = "Avancer dans le morceau" }
                    .pointerInput(item.key) { detectTapGestures { x ->
                        val at = (x.x / size.width).coerceIn(0f, 1f)
                        // dans le reflet, on va au début de la section
                        val to = drawn?.parts?.firstOrNull { x.y > lineOf(height).toPx() && at >= it.from && at < it.to }?.from ?: at
                        if (length > 0) env.link.seek((to * length).toLong())
                    } }
                    .pointerInput(item.key) {
                        detectHorizontalDragGestures(onDragEnd = { go() }, onDragCancel = { dragging = null }) { c, _ -> (c.position.x / size.width).coerceIn(0f, 1f).let { dragging = it; head = it } }
                    },
                pulse = { breath },
            ) { head.coerceAtLeast(0f) }
            // les temps posés au pied de l'onde
            Box(Modifier.fillMaxWidth().height(lineOf(height))) {
                Tag(Durations.show(second).ifEmpty { "0:00" }, Flame, Modifier.align(Alignment.BottomStart))
                Tag(if (whole > 0) Durations.show(whole) else item.duration, Bone, Modifier.align(Alignment.BottomEnd))
            }
        }
        PartNames(outline, here) { if (length > 0) env.link.seek((it.from * length).toLong()) }
        if (bpm && outline != null && outline.bpm > 0) Hint("${outline.bpm.roundToInt()} BPM", Modifier.align(Alignment.End))
    }
}

/** Un temps dans sa petite étiquette noire. */
@Composable
fun Tag(text: String, color: Color, modifier: Modifier) {
    if (text.isNotEmpty()) Text(text, modifier.background(Color.Black.copy(alpha = 0.85f)).padding(horizontal = 4.dp), color = color, fontSize = 11.sp, lineHeight = 15.sp)
}

/** Le nom des sections sous l'onde, là où il tient ; un appui va au début. `now` : celle qu'on entend, -1 s'il n'y en a pas. */
@Composable
fun PartNames(outline: Outline?, now: Int = -1, onPick: ((Part) -> Unit)? = null) = BoxWithConstraints(Modifier.fillMaxWidth().height(if (onPick != null) 20.dp else 15.dp)) {
    for ((i, p) in outline?.parts.orEmpty().withIndex()) {
        val wide = maxWidth * (p.to - p.from)
        val label = if (wide >= (p.kind.label.length * 6.4f + 6).dp) p.kind.label else ""
        Box(
            Modifier.offset(x = maxWidth * p.from).width(wide).fillMaxHeight().then(if (onPick != null) Modifier.clickable { onPick(p) } else Modifier).semantics { contentDescription = p.kind.label },
            contentAlignment = Alignment.CenterStart,
        ) {
            if (label.isNotEmpty()) Text(label, Modifier.padding(start = 2.dp), color = if (i == now) Bone else Muted, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, softWrap = false)
        }
    }
}

/** Les couleurs des sections, comme sur le PC et dans djay. */
fun partColor(k: Part.Kind): Color = when (k) {
    Part.Kind.INTRO, Part.Kind.OUTRO -> Color(0xFF007AFB)
    Part.Kind.BREAK -> Color(0xFF718294)
    Part.Kind.DROP -> Color(0xFF6A4DFF)
    // les nôtres, tant qu'une capture de djay ne les montre pas
    Part.Kind.GROOVE -> Color(0xFF2FC4A8)
    Part.Kind.VERSE -> Color(0xFF4FB286)
    Part.Kind.CHORUS -> Color(0xFFB04DFF)
    Part.Kind.BUILD -> Color(0xFFE8AC4A)
    Part.Kind.BREAKDOWN -> Color(0xFF56708C)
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
 * L'image d'une page : debout, en haut sur toute la largeur et jusque sous l'heure du téléphone ; couché, sur toute la hauteur à gauche.
 * `side` : à droite du titre ; `foot` : sous lui, sur l'image.
 * `images` : de la plus belle à la plus sûre ; on passe à la suivante quand une manque.
 */
@Composable
fun Hero(images: List<String>, title: String, under: String, modifier: Modifier, zoom: Float = 1f, side: (@Composable () -> Unit)? = null, foot: (@Composable () -> Unit)? = null, onUnder: (() -> Unit)? = null) {
    val missing = remember(images) { mutableStateListOf<String>() }
    val image = images.firstOrNull { it !in missing }
    val low = lying()
    Box(modifier.clipToBounds().background(Slab)) {
        if (image != null) AsyncImage(image, null, Modifier.fillMaxSize().scale(zoom), contentScale = ContentScale.Crop, onError = { missing.add(image) })
        else Icon(Glyph.DISC, Edge, 96.dp, Modifier.align(Alignment.Center))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Crypt.copy(alpha = 0.55f), 0.25f to Color.Transparent, (if (foot != null) 0.35f else 0.5f) to Color.Transparent, (if (foot != null) 0.72f else 1f) to Crypt.copy(alpha = if (foot != null) 0.62f else 1f), 1f to Crypt)))
        // couché, l'image se fond aussi dans la page à sa droite
        if (low) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0.7f to Color.Transparent, 1f to Crypt)))
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = Bone, fontFamily = Sora, fontSize = if (low) 23.sp else 27.sp, lineHeight = if (low) 29.sp else 34.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (under.isNotEmpty()) Text(under, (if (onUnder != null) Modifier.clickable(onClick = onUnder) else Modifier).padding(vertical = 4.dp), color = Bone.copy(alpha = 0.85f), fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (side != null) side()
            }
            if (foot != null) foot()
        }
    }
}

/**
 * Une page à image. Debout, l'image ouvre la page et défile avec elle ; couché, elle reste à gauche et la page défile à droite.
 * `page` reçoit l'image à mettre en tête, ou `null` si elle est déjà placée.
 */
@Composable
fun Paged(env: Env, ratio: Float, hero: @Composable (Modifier) -> Unit, action: (@Composable () -> Unit)? = null, page: @Composable ((@Composable () -> Unit)?) -> Unit) {
    if (lying()) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(0.4f).fillMaxHeight()) {
                hero(Modifier.fillMaxSize())
                BackOver(env, action)
            }
            Box(Modifier.weight(0.6f).fillMaxHeight().windowInsetsPadding(WindowInsets.statusBars).padding(top = 8.dp)) { page(null) }
        }
    } else {
        Box(Modifier.fillMaxSize()) {
            page { hero(Modifier.fillMaxWidth().aspectRatio(ratio)) }
            BackOver(env, action)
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
