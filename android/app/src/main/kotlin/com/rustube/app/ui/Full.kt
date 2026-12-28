package com.rustube.app.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.rustube.app.play.PlayState
import com.rustube.core.Library
import kotlinx.coroutines.delay

/** Le plein écran : pochette, titre et onde, écran toujours allumé. Les boutons s'effacent ; un appui les ramène. */
@Composable
fun FullScreen(env: Env, lib: Library, play: PlayState) {
    val item = play.current
    StayAwake(true)
    HideBars()
    var touch by remember { mutableStateOf(0) }
    var shown by remember { mutableStateOf(true) }
    LaunchedEffect(touch) {
        shown = true
        delay(5_000)
        shown = false
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)
            .clickable(remember { MutableInteractionSource() }, indication = null) { touch++ },
    ) {
        if (item == null) {
            Hint("Rien ne joue. Choisis un morceau.", Modifier.align(Alignment.Center))
        } else {
            val words: @Composable () -> Unit = {
                Text(item.title.ifEmpty { "Sans titre" }, color = Bone, fontFamily = Anton, fontSize = 34.sp, lineHeight = 40.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Spacer(Modifier.height(4.dp))
                Text(if (play.loading) "Chargement…" else item.artist, color = Muted, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(18.dp))
                WaveBar(env, play, item, 90.dp)
                Spacer(Modifier.height(10.dp))
                // effacés, les boutons gardent leur place mais ne répondent plus : le premier appui les ramène
                Box {
                    Row(Modifier.fillMaxWidth().alpha(if (shown) 1f else 0f), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        IconTap(Glyph.PREVIOUS, "Morceau précédent", size = 56.dp, icon = 30.dp) { touch++; env.link.previous() }
                        IconTap(if (play.playing) Glyph.PAUSE else Glyph.PLAY, if (play.playing) "Pause" else "Lecture", OnFlame, Flame, size = 68.dp, icon = 34.dp) { touch++; env.link.toggle() }
                        IconTap(Glyph.NEXT, "Morceau suivant", size = 56.dp, icon = 30.dp) { touch++; env.link.next() }
                        FlameTap(lib.isLit(item), size = 56.dp) { touch++; env.flame(item) }
                    }
                    if (!shown) Box(Modifier.matchParentSize().clickable(remember { MutableInteractionSource() }, indication = null) { touch++ })
                }
            }
            if (maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize().padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(env, item, Modifier.fillMaxHeight(0.9f).aspectRatio(1f), big = true, corner = 14.dp)
                    Spacer(Modifier.width(28.dp))
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { words() }
                }
            } else {
                Column(Modifier.fillMaxSize().padding(20.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                    Cover(env, item, Modifier.fillMaxWidth().aspectRatio(1f), big = true, corner = 14.dp)
                    Spacer(Modifier.height(28.dp))
                    words()
                }
            }
        }
        if (shown) Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { IconTap(Glyph.CLOSE, "Quitter le plein écran", Muted) { env.back() } }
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
