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

/** La ligne où l'onde est posée, en part de la hauteur ; dessous, son reflet. Comme sur le PC. */
const val BASELINE = 0.70f

/** En haut de ce qui est joué : la couleur de l'appli, plus chaude. */
private val WARM = lerp(Flame, Color(0xFFFFB040), 0.45f)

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
 * L'onde en barres posées sur une ligne, avec leur reflet : jouée en couleur, à venir en blanc cassé.
 * Un trait fin tant qu'elle n'est pas là ; elle pousse quand elle arrive.
 * @param at part déjà jouée, lue au moment de dessiner
 * @param pulse de 0 à 1 : l'onde se gonfle sous la tête de lecture ; négatif : pas de tête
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
    }
}

/** Des barres calées sur les pixels, toutes pareilles : le plus fort de leur tranche, pour que les coups restent nets. */
private fun DrawScope.bars(m: Morph, t: Float, head: Float, beat: Float, small: Boolean) {
    val base = (size.height * BASELINE).roundToInt().toFloat()
    val down = size.height - base - 1
    val wide = 2.dp.toPx().roundToInt().coerceAtLeast(1)
    val step = wide + 1.dp.toPx().roundToInt().coerceAtLeast(1)
    val n = (size.width / step).toInt()
    val x0 = size.width * head
    val reach = 20.dp.toPx()
    val idle = if (small) 0.80f else 0.90f
    val played = Brush.verticalGradient(0f to WARM, 1f to Flame, startY = 0f, endY = base)
    for (i in 0 until n) {
        val x = (i * step).toFloat()
        val near = (x - x0) / reach
        val swell = if (beat >= 0f) 1f + 0.08f * (0.5f + 0.5f * beat) * exp(-near * near) else 1f
        val done = if (head > 0f) ((x0 - x) / step).coerceIn(0f, 1f) else 0f
        val from = i * POINTS / n
        val to = ((i + 1) * POINTS / n).coerceIn(from + 1, POINTS)
        var v = 0f
        for (j in from until to) for (k in 0..2) v = maxOf(v, m.at(j, k, t))
        v = (v * swell).coerceAtMost(1f)
        val h = (v * base).roundToInt().coerceAtLeast(1).toFloat()
        val low = (v * down).roundToInt().coerceAtLeast(1).toFloat()
        if (done < 1f) {
            drawRect(Bone.copy(alpha = idle), Offset(x, base - h), Size(wide.toFloat(), h))
            drawRect(Bone.copy(alpha = idle * 0.36f), Offset(x, base + 1), Size(wide.toFloat(), low))
        }
        if (done > 0f) {
            drawRect(played, Offset(x, base - h), Size(wide.toFloat(), h), alpha = done)
            drawRect(Flame.copy(alpha = 0.40f * done), Offset(x, base + 1), Size(wide.toFloat(), low))
        }
    }
}
