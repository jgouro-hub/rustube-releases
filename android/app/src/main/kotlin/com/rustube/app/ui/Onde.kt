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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rustube.core.Outline
import com.rustube.core.Part
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt

/** La ligne où l'onde est posée, en part de la hauteur ; dessous, son reflet. Comme sur le PC. */
const val BASELINE = 0.70f

/** Sous le reflet : un peu d'air, puis le liseré des sections. */
val FOOT = 5.dp

/** La hauteur où l'onde est posée. */
fun lineOf(height: Dp): Dp = (height - FOOT) * BASELINE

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
 * Le reflet prend la teinte des sections et s'éteint vers le bas ; dessous, un liseré de leur couleur.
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
            val parts = shown?.parts.orEmpty()
            bars(morph, run.value, head, beat, parts)
        }
    }
}

/** Les paliers d'une barre, du pied à la pointe, adoucis. */
private fun ramp(foot: Color, deep: Color, vivid: Color, tip: Color, base: Float): Brush {
    val stops = Array(9) { i ->
        // du haut vers le pied ; la courbe part doucement et arrive doucement
        val t = 1f - i / 8f
        val u = 0.75f * t * t * (3f - 2f * t) + 0.25f * t
        val c = when {
            u < 0.45f -> lerp(foot, deep, u / 0.45f)
            u < 0.80f -> lerp(deep, vivid, (u - 0.45f) / 0.35f)
            else -> lerp(vivid, tip, (u - 0.80f) / 0.20f)
        }
        i / 8f to c
    }
    return Brush.verticalGradient(*stops, startY = 0f, endY = base)
}

/** Un reflet : net contre la ligne, il s'éteint vers le bas. */
private fun mirror(c: Color, top: Float, bottom: Float): Brush =
    Brush.verticalGradient(*Array(6) { i -> i / 5f to c.copy(alpha = 0.62f * (1f - i / 5f).pow(1.7f)) }, startY = top, endY = bottom)

/** Des barres calées sur les pixels, toutes pareilles : le plus fort de leur tranche, pour que les coups restent nets. */
private fun DrawScope.bars(m: Morph, t: Float, head: Float, beat: Float, parts: List<Part>) {
    val foot = size.height - FOOT.toPx()
    val base = (foot * BASELINE).roundToInt().toFloat()
    val under = base + 1.dp.toPx().roundToInt().coerceAtLeast(1)
    val down = (foot - under).coerceAtLeast(1f)
    val wide = 2.dp.toPx().roundToInt().coerceAtLeast(1)
    val step = wide + 1.dp.toPx().roundToInt().coerceAtLeast(1)
    val n = (size.width / step).toInt()
    val x0 = size.width * head
    val reach = 20.dp.toPx()
    val tip = lerp(Flame, Color.White, 0.30f)
    val idle = ramp(lerp(Color.Black, Bone, 0.50f), lerp(Color.Black, Bone, 0.64f), lerp(Color.Black, Bone, 0.84f), Bone, base)
    val played = ramp(lerp(Color.Black, Flame, 0.56f), lerp(Color.Black, Flame, 0.76f), Flame, tip, base)
    // un peu de lumière sur ce qui vient d'être joué, juste avant la tête
    val glow = Brush.verticalGradient(listOf(tip.copy(alpha = 0.45f), tip.copy(alpha = 0f)), startY = 0f, endY = base)
    val plain = mirror(Bone, under, foot)
    // joué ou non, le reflet garde la teinte de sa section
    val tints = parts.map { mirror(lerp(Bone, partColor(it.kind), 0.5f), under, foot) }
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
        val spot = (x + wide / 2f) / size.width
        val bar = Size(wide.toFloat(), h)
        if (done < 1f) drawRect(idle, Offset(x, base - h), bar)
        if (done > 0f) {
            drawRect(played, Offset(x, base - h), bar, alpha = done)
            val lift = (1f - (x0 - x) / (0.07f * size.width)).coerceIn(0f, 1f)
            if (lift > 0f) drawRect(glow, Offset(x, base - h), bar, alpha = lift * lift)
        }
        drawRect(tints.getOrNull(parts.indexOfFirst { spot >= it.from && spot < it.to }) ?: plain, Offset(x, under), Size(wide.toFloat(), low))
    }
    // le liseré des sections ; celui qu'on entend est plus vif
    val thick = 2.dp.toPx()
    for (p in parts) {
        val here = head > 0f && head >= p.from && head < p.to
        val a = size.width * p.from
        val w = size.width * p.to - a - if (p.to < 1f) thick else 0f
        if (w > 0f) drawRect(partColor(p.kind).copy(alpha = if (here) 1f else 0.6f), Offset(a, size.height - thick), Size(w, thick))
    }
}
