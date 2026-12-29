package com.rustube.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rustube.app.R
import com.rustube.core.Item

// Les couleurs de Rustube sur PC : gris et presque noir, texte couleur d'os, rouge pour l'action principale et les flammes.
val Crypt = Color(0xFF111112)
val Slab = Color(0xFF1D1D1F)
val Field = Color(0xFF0B0B0C)
val Edge = Color(0xFF3C3C40)
val Bone = Color(0xFFECEBE7)
val Muted = Color(0xFF9E9EA3)
val Flame = Color(0xFFEE2634)
val OnFlame = Color.White

/** Le nom de l'appli seulement. */
val Anton = FontFamily(Font(R.font.anton_regular))

/** Les titres. */
val Sora = FontFamily(Font(R.font.sora_extrabold))

private val Scheme = darkColorScheme(
    primary = Flame, onPrimary = OnFlame, secondary = Muted, onSecondary = Crypt, tertiary = Muted, onTertiary = Crypt,
    background = Crypt, onBackground = Bone, surface = Slab, onSurface = Bone, surfaceVariant = Slab, onSurfaceVariant = Muted,
    surfaceContainer = Slab, surfaceContainerHigh = Slab, surfaceContainerHighest = Slab, surfaceContainerLow = Slab, surfaceContainerLowest = Field,
    primaryContainer = Slab, onPrimaryContainer = Bone, secondaryContainer = Slab, onSecondaryContainer = Bone,
    outline = Edge, outlineVariant = Edge, error = Flame, onError = OnFlame,
)

@Composable
fun RustubeTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Scheme, content = content)

/** Les pictogrammes, dessinés ici (dans un carré de 24). `filled` : plein, sinon au trait. */
enum class Glyph(val path: String, val filled: Boolean) {
    PLAY("M8,5 L19,12 L8,19 Z", true),
    PAUSE("M7,5 H10.5 V19 H7 Z M13.5,5 H17 V19 H13.5 Z", true),
    NEXT("M6,6 L14.5,12 L6,18 Z M16,6 H18.5 V18 H16 Z", true),
    PREVIOUS("M18,6 L9.5,12 L18,18 Z M5.5,6 H8 V18 H5.5 Z", true),
    FLAME("M12,2 C12,2 13,6 16,9 C18.5,11.5 19.5,13.8 19.5,16 C19.5,19.9 16.1,22 12,22 C7.9,22 4.5,19.9 4.5,16 C4.5,13.5 5.8,11.6 7.2,10.2 C7.6,11.8 8.4,12.8 9.5,13.2 C9.2,9.5 10.2,5 12,2 Z", true),
    FLAME_OFF("M12,3.5 C12.4,5.6 13.6,7.8 15.6,9.8 C17.8,12 18.5,14 18.5,16 C18.5,19.2 15.6,21 12,21 C8.4,21 5.5,19.2 5.5,16 C5.5,14.4 6.1,13.1 6.9,12 C7.5,13.3 8.6,14.2 10.4,14.4 C9.9,10.9 10.7,6.6 12,3.5 Z", false),
    CHECK("M5,12.5 L10,17.5 L19,7", false),
    PLUS("M12,5 V19 M5,12 H19", false),
    SEARCH("M4,10.5 a6.5,6.5 0 1,0 13,0 a6.5,6.5 0 1,0 -13,0 Z M15.5,15.5 L20,20", false),
    HOME("M4,11 L12,4 L20,11 M6.5,9.5 V19.5 H17.5 V9.5", false),
    LIST("M5,7 H19 M5,12 H19 M5,17 H14", false),
    BACK("M14.5,5 L7.5,12 L14.5,19", false),
    CLOSE("M6,6 L18,18 M18,6 L6,18", false),
    DISC("M3.5,12 a8.5,8.5 0 1,0 17,0 a8.5,8.5 0 1,0 -17,0 Z M9.5,12 a2.5,2.5 0 1,0 5,0 a2.5,2.5 0 1,0 -5,0 Z", false),
    SHELF("M5,5 V19 M9.5,5 V19 M13.5,5.5 L18.5,18.5", false),
    AHEAD("M5,6 L12,12 L5,18 M12,6 L19,12 L12,18", false),
    DOWN("M12,4 V15 M7,10.5 L12,15.5 L17,10.5 M5,20 H19", false),
    WAITING("M4,12 a8,8 0 1,0 16,0 a8,8 0 1,0 -16,0 Z M12,7.5 V12 L15,14", false),
    CLOUD("M7,18 H17 a4,4 0 0,0 0.5,-7.9 a5.5,5.5 0 0,0 -10.6,1.2 A3.5,3.5 0 0,0 7,18 Z", false),
}

@Composable
fun Icon(glyph: Glyph, tint: Color = Bone, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    val path = remember(glyph) { PathParser().parsePathString(glyph.path).toPath() }
    Canvas(modifier.size(size)) {
        val k = this.size.minDimension / 24f
        scale(k, k, pivot = Offset.Zero) {
            if (glyph.filled) drawPath(path, tint) else drawPath(path, tint, style = Stroke(width = 2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** Un bouton rond avec un pictogramme. `label` : ce qu'il fait, pour les lecteurs d'écran. */
@Composable
fun IconTap(glyph: Glyph, label: String, tint: Color = Bone, back: Color = Color.Transparent, size: Dp = 44.dp, icon: Dp = 24.dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(back).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(glyph, tint, icon) }
}

/** La flamme : allumée, elle est rouge et pleine. */
@Composable
fun FlameTap(lit: Boolean, size: Dp = 44.dp, onClick: () -> Unit) =
    IconTap(if (lit) Glyph.FLAME else Glyph.FLAME_OFF, if (lit) "Retirer des bangers" else "Ajouter aux bangers", if (lit) Flame else Muted, size = size, onClick = onClick)

/** Le bouton de l'action principale : rouge, texte blanc. */
@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, glyph: Glyph? = null, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(6.dp)).background(Flame).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (glyph != null) {
            Icon(glyph, OnFlame, 20.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = OnFlame, fontSize = 16.sp)
    }
}

/** Un bouton secondaire : gris. `on` : l'état est actif (coché). */
@Composable
fun PlainButton(text: String, modifier: Modifier = Modifier, glyph: Glyph? = null, on: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(6.dp)).background(Slab).border(1.dp, if (on) Bone else Edge, RoundedCornerShape(6.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (glyph != null) {
            Icon(glyph, if (on) Bone else Muted, 20.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = Bone, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Un titre d'écran ou de section, dans la police des titres. */
@Composable
fun Title(text: String, modifier: Modifier = Modifier, small: Boolean = false) =
    Text(text, modifier, color = Bone, fontFamily = Sora, fontSize = if (small) 17.sp else 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, modifier, color = Muted, fontSize = 14.sp)

/** La pochette d'un morceau et son icône de lecture. `playing` : c'est lui le morceau en cours. */
@Composable
fun PlayFace(env: Env, item: Item, playing: Boolean, size: Dp, onPlay: () -> Unit) {
    val going = playing && env.link.state.collectAsStateWithLifecycle().value.playing
    Box(
        Modifier.size(size).clickable(role = Role.Button) { if (playing) env.link.toggle() else onPlay() }.semantics { contentDescription = if (going) "Pause" else "Écouter ${item.title}" },
        contentAlignment = Alignment.Center,
    ) {
        Face(env, item, Modifier.size(size))
        Box(Modifier.size(size * 0.54f).background(Color.Black.copy(alpha = 0.55f), CircleShape))
        Icon(if (going) Glyph.PAUSE else Glyph.PLAY, if (playing) Flame else Bone, size * 0.36f)
    }
}

/**
 * La ligne d'un morceau. Un appui ouvre sa fiche ; seule l'icône de lecture, sur la pochette, le lance ou le met en pause.
 * @param extra un bouton de plus à droite, avant la flamme
 */
@Composable
fun TrackRow(env: Env, item: Item, lit: Boolean, playing: Boolean, onOpen: () -> Unit, onPlay: () -> Unit, onFlame: () -> Unit, extra: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        PlayFace(env, item, playing, 52.dp, onPlay)
        Spacer(Modifier.width(12.dp))
        val words: @Composable (Modifier) -> Unit = { m ->
            Column(m) {
                Text(item.title.ifEmpty { "Sans titre" }, color = if (playing) Flame else Bone, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val under = listOf(item.artist, item.duration).filter { it.isNotEmpty() }.joinToString("  ·  ")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (under.isNotEmpty()) Text(under, Modifier.weight(1f, fill = false).padding(end = 10.dp), color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    GenreTag(item)
                }
            }
        }
        val wave: @Composable (Modifier) -> Unit = { m ->
            Wave(outline(env, item), m.padding(vertical = 2.dp), small = true) { if (playing) 1f else 0f }
        }
        // la place se partage : l'onde à côté du titre quand la ligne est longue, dessous sinon
        BoxWithConstraints(Modifier.weight(1f)) {
            if (maxWidth > 420.dp) Row(verticalAlignment = Alignment.CenterVertically) {
                words(Modifier.weight(0.42f))
                Spacer(Modifier.width(14.dp))
                wave(Modifier.weight(0.58f).height(44.dp))
            } else Column {
                words(Modifier)
                wave(Modifier.fillMaxWidth().height(28.dp))
            }
        }
        if (extra != null) extra()
        FlameTap(lit, onClick = onFlame)
    }
}

@Composable
fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(Slab))
