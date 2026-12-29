package com.rustube.app.ui

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.rustube.core.Outline
import kotlin.math.exp

/** Une couche : sa bande dans l'onde, sa couleur au cœur et au bord. */
private class Band(val k: Int, val core: Color, val rim: Color)

/** Aigus, médiums, basses : du plus haut au plus bas. Un spectre blanc ; le rouge n'est qu'un liseré des basses, comme sur le PC. */
private val BANDS = listOf(
    Band(0, Color(0xFF96A6BA), Color(0xFF96A6BA)),
    Band(2, Color(0xFFD6D4CE), Color(0xFFBCBAB8)),
    Band(1, Color(0xFFFFFCF6), lerp(Color(0xFFECE6E0), Flame, 0.72f)),
)

/** Un voile de plus en plus plein vers le milieu : part de la hauteur, opacité. */
private val VEILS = listOf(1f to 0.30f, 0.84f to 0.40f, 0.66f to 0.60f, 0.48f to 1f)
private val VEILS_SMALL = listOf(1f to 0.45f, 0.62f to 1f)

/** Opacité au cœur et au bord de chaque couche : les aigus sont un voile, les basses une matière. */
private val HEART = floatArrayOf(0.80f, 0.92f, 1f)
private val RIM = floatArrayOf(0.22f, 0.35f, 0.60f)

/** Lignes de points d'une couche, de haut en bas : part de la hauteur. La première et la dernière débordent d'un rien, transparentes. */
private val ROWS = floatArrayOf(-1f, -1f, -0.45f, 0.45f, 1f, 1f)

/** Le dessin en dégradé continu ; gardé d'une image à l'autre pour ne rien allouer. */
private class Mesh {
    val paint = android.graphics.Paint().apply { isAntiAlias = true }
    var xy = FloatArray(0)
    var colors = IntArray(0)
    var order = ShortArray(0)
    private var n = -1

    fun size(columns: Int) {
        if (columns == n) return
        n = columns
        xy = FloatArray(columns * 6 * 2)
        colors = IntArray(columns * 6)
        order = ShortArray((columns - 1) * 5 * 6)
        var o = 0
        for (i in 0 until columns - 1) for (j in 0 until 5) {
            val a = i * 6 + j
            for (v in intArrayOf(a, a + 1, a + 6, a + 1, a + 6, a + 7)) order[o++] = v.toShort()
        }
    }
}

private const val POINTS = Outline.COLUMNS

/** Les hauteurs adoucies d'une onde ; à plat quand elle manque. */
private fun soften(o: Outline?): FloatArray {
    val out = FloatArray(POINTS * 3)
    if (o == null) return out
    val bell = floatArrayOf(1f, 4f, 6f, 4f, 1f)
    for (i in 0 until POINTS) for (k in 0..2) {
        var s = 0f
        for (d in -2..2) s += bell[d + 2] * o.level((i + d).coerceIn(0, POINTS - 1), k)
        out[i * 3 + k] = s / 16f
    }
    return out
}

/** Ce qui est à l'écran : l'onde d'avant devient celle d'après. */
private class Morph(var from: FloatArray, var to: FloatArray) {
    /** Hauteur du point `i` quand la transformation en est à `t` (0 à 1), la gauche en avance sur la droite. */
    fun at(i: Int, k: Int, t: Float): Float {
        if (t >= 1f) return to[i * 3 + k]
        val p = (t * 1.5f - 0.5f * i / POINTS).coerceIn(0f, 1f)
        val e = 1f - (1f - p) * (1f - p) * (1f - p)
        val a = from[i * 3 + k]
        return a + (to[i * 3 + k] - a) * e
    }

    fun now(t: Float) = FloatArray(POINTS * 3) { at(it / 3, it % 3, t) }
}

/**
 * L'onde en trois matières : basses blanches et pleines au liseré rouge, médiums gris clair, aigus en voile, fondues vers le bord.
 * Un trait fin tant qu'elle n'est pas là ; elle pousse quand elle arrive.
 * @param at part déjà jouée, lue au moment de dessiner
 * @param pulse de 0 à 1 : l'onde se gonfle sous la tête de lecture et un halo respire ; négatif : pas de tête
 */
@Composable
fun Wave(outline: Outline?, modifier: Modifier, small: Boolean = false, pulse: () -> Float = { -1f }, at: () -> Float) {
    val morph = remember { soften(outline).let { Morph(it, it) } }
    var shown by remember { mutableStateOf(outline) }
    val run = remember { Animatable(1f) }
    val first = remember { booleanArrayOf(outline != null) }
    LaunchedEffect(outline) {
        // une onde déjà connue quand la ligne apparaît est là d'emblée : rien ne bouge pendant qu'on défile
        if (first[0]) { first[0] = false; return@LaunchedEffect }
        if (outline == null && shown == null) return@LaunchedEffect
        morph.from = morph.now(run.value)
        morph.to = soften(outline)
        run.snapTo(0f)
        shown = outline
        run.animateTo(1f, tween(if (small) 500 else 800, easing = FastOutSlowInEasing))
    }
    val path = remember { Path() }
    val mesh = remember { Mesh() }
    Canvas(modifier) {
        val head = at()
        val beat = pulse()
        if (shown == null && run.value >= 1f) {
            val y = size.height / 2
            drawLine(Edge, Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx())
            if (head > 0f) drawLine(Flame, Offset(0f, y), Offset(size.width * head, y), 1.5.dp.toPx())
        } else {
            silhouettes(morph, run.value, path, mesh, head, beat, small)
        }
        if (beat >= 0f && head > 0f) {
            val x = size.width * head
            val w = 16.dp.toPx()
            val glow = 0.10f + 0.20f * beat
            drawRect(
                Brush.horizontalGradient(0f to Color.Transparent, 0.5f to Color.White.copy(alpha = glow), 1f to Color.Transparent, startX = x - w, endX = x + w),
                Offset(x - w, 0f), Size(w * 2, size.height),
            )
            drawRect(Bone, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
        }
    }
}

private fun DrawScope.silhouettes(m: Morph, t: Float, path: Path, mesh: Mesh, head: Float, beat: Float, small: Boolean) {
    val mid = size.height / 2
    val least = 0.75.dp.toPx()
    val x0 = size.width * head
    val reach = 20.dp.toPx()
    // à la place : assez de points pour rester lisse, pas plus
    val n = (size.width / 2.dp.toPx()).toInt().coerceIn(24, POINTS)
    val dim = if (small) 0.28f else 0.50f
    val edge = if (small) 0.0001f else (13.dp.toPx() / size.width)
    val heights = FloatArray(n + 1)
    // dégradé par points : dessiné par la carte graphique depuis Android 10 ; avant, des couches de plus en plus pleines
    val smooth = Build.VERSION.SDK_INT >= 29
    if (smooth) mesh.size(n + 1)
    for ((layer, band) in BANDS.withIndex()) {
        val k = band.k
        for (i in 0..n) {
            val f = i.toFloat() / n * (POINTS - 1)
            val a = f.toInt()
            val b = (a + 1).coerceAtMost(POINTS - 1)
            val h = m.at(a, k, t).let { it + (m.at(b, k, t) - it) * (f - a) }
            val d = (size.width * i / n - x0) / reach
            val swell = if (beat >= 0f) 1f + 0.22f * (0.5f + 0.5f * beat) * exp(-d * d) else 1f
            heights[i] = (h * mid * swell).coerceIn(least, mid)
        }
        if (smooth) {
            val blend = if (small) 1f else 26.dp.toPx()
            for (i in 0..n) {
                val x = size.width * i / n
                val h = heights[i]
                val feather = minOf(1.dp.toPx(), h * 0.5f)
                val d = if (head <= 0f) 0f else if (head >= 1f) 1f else (0.5f - (x - x0) / blend).coerceIn(0f, 1f)
                val dark = dim * (1f - d * d * (3 - 2 * d))
                val side = lerp(band.rim, Crypt, dark)
                val heart = lerp(band.core, Crypt, dark).copy(alpha = HEART[layer]).toArgb()
                val rim = side.copy(alpha = RIM[layer]).toArgb()
                val none = side.copy(alpha = 0f).toArgb()
                for (j in 0 until 6) {
                    val at = i * 6 + j
                    mesh.xy[at * 2] = x
                    mesh.xy[at * 2 + 1] = mid + ROWS[j] * h + (if (j == 0) -feather else if (j == 5) feather else 0f)
                    mesh.colors[at] = when (j) { 0, 5 -> none; 1, 4 -> rim; else -> heart }
                }
            }
            drawContext.canvas.nativeCanvas.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES, mesh.xy.size, mesh.xy, 0, null, 0, mesh.colors, 0, mesh.order, 0, mesh.order.size, mesh.paint)
            continue
        }
        for ((part, alpha) in if (small) VEILS_SMALL else VEILS) {
            // du bord vers le cœur
            val color = lerp(band.core, band.rim, ((part - 0.48f) / 0.4f).coerceIn(0f, 1f))
            val off = lerp(color, Crypt, dim)
            val brush = when {
                head <= 0f -> Brush.horizontalGradient(listOf(off, off))
                head >= 1f -> Brush.horizontalGradient(listOf(color, color))
                else -> Brush.horizontalGradient(0f to color, (head - edge).coerceAtLeast(0f) to color, (head + edge).coerceAtMost(1f) to off, 1f to off)
            }
            path.rewind()
            for (i in 0..n) {
                val x = size.width * i / n
                val y = mid - heights[i] * part
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            for (i in n downTo 0) path.lineTo(size.width * i / n, mid + heights[i] * part)
            path.close()
            drawPath(path, brush, alpha)
        }
    }
}
