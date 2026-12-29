package com.rustube.app.ui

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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.rustube.core.Outline
import kotlin.math.exp
import kotlin.math.roundToInt

/** Une couche : sa bande dans l'onde, sa couleur. */
private class Band(val k: Int, val color: Color)

/** Aigus bleu-gris, médiums rouge sourd, basses blanches : du plus haut au plus bas, comme sur le PC. */
private val BANDS = listOf(Band(0, Color(0xFF566C86)), Band(2, lerp(Color(0xFF78706C), Flame, 0.5f)), Band(1, Color(0xFFE2DED6)))

private const val POINTS = Outline.COLUMNS

/** Les hauteurs adoucies d'une onde ; à plat quand elle manque. */
private fun soften(o: Outline?): FloatArray {
    val out = FloatArray(POINTS * 3)
    if (o == null) return out
    val bell = floatArrayOf(1f, 6f, 1f)
    for (i in 0 until POINTS) for (k in 0..2) {
        var s = 0f
        for (d in -1..1) s += bell[d + 1] * o.level((i + d).coerceIn(0, POINTS - 1), k)
        out[i * 3 + k] = s / 8f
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
 * L'onde en barres de pixels, en trois couleurs : aigus, médiums, basses.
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
    Canvas(modifier) {
        val head = at()
        val beat = pulse()
        if (shown == null && run.value >= 1f) {
            val y = size.height / 2
            drawLine(Edge, Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx())
            if (head > 0f) drawLine(Flame, Offset(0f, y), Offset(size.width * head, y), 1.5.dp.toPx())
        } else {
            bars(morph, run.value, head, beat, small)
        }
        if (beat >= 0f && head > 0f) {
            val x = size.width * head
            val w = 16.dp.toPx()
            val glow = 0.03f + 0.08f * beat
            drawRect(
                Brush.horizontalGradient(0f to Color.Transparent, 0.5f to Color.White.copy(alpha = glow), 1f to Color.Transparent, startX = x - w, endX = x + w),
                Offset(x - w, 0f), Size(w * 2, size.height),
            )
            drawRect(Bone, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
        }
    }
}

/** Des barres calées sur les pixels, toutes pareilles : le plus fort de leur tranche, pour que les coups restent nets. */
private fun DrawScope.bars(m: Morph, t: Float, head: Float, beat: Float, small: Boolean) {
    val mid = (size.height / 2).roundToInt().toFloat()
    val wide = (if (small) 1.5.dp else 2.dp).toPx().roundToInt().coerceAtLeast(1)
    val step = wide + 1.dp.toPx().roundToInt().coerceAtLeast(1)
    val n = (size.width / step).toInt()
    val x0 = size.width * head
    val reach = 20.dp.toPx()
    val blend = if (small) 1f else 26.dp.toPx()
    val dim = if (small) 0.28f else 0.55f
    for (i in 0 until n) {
        val x = (i * step).toFloat()
        val near = (x - x0) / reach
        val swell = if (beat >= 0f) 1f + 0.10f * (0.5f + 0.5f * beat) * exp(-near * near) else 1f
        val d = if (head <= 0f) 0f else if (head >= 1f) 1f else (0.5f - (x - x0) / blend).coerceIn(0f, 1f)
        val dark = dim * (1f - d * d * (3 - 2 * d))
        val from = i * POINTS / n
        val to = ((i + 1) * POINTS / n).coerceIn(from + 1, POINTS)
        for (b in BANDS) {
            var v = 0f
            for (j in from until to) v = maxOf(v, m.at(j, b.k, t))
            val h = (v * mid * swell).coerceAtMost(mid).roundToInt().coerceAtLeast(1).toFloat()
            drawRect(lerp(b.color, Crypt, dark), Offset(x, mid - h), Size(wide.toFloat(), h * 2))
        }
    }
}
