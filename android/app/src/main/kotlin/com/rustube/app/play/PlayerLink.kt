package com.rustube.app.play

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import com.rustube.core.Item
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Ce que l'écran sait du lecteur. */
data class PlayState(
    val queue: List<Item> = emptyList(),
    /** Place du morceau en cours dans la file ; -1 : rien. */
    val index: Int = -1,
    val playing: Boolean = false,
    /** Le son se charge. */
    val loading: Boolean = false,
) {
    val current: Item? get() = queue.getOrNull(index)
}

/** Le fil entre l'écran et le lecteur (qui vit dans son service). */
class PlayerLink(context: Context, private val locator: Locator) {
    private val app = context.applicationContext
    private var controller: MediaController? = null
    private val pending = ArrayList<(MediaController) -> Unit>()
    private var connecting = false
    private val out = MutableStateFlow(PlayState())
    val state: StateFlow<PlayState> = out

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish(player)
    }

    /** À l'ouverture de l'écran : retrouve le lecteur s'il joue déjà. */
    fun connect() = link { }

    private fun link(action: (MediaController) -> Unit) {
        controller?.let { return action(it) }
        pending.add(action)
        if (connecting) return
        connecting = true
        val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
        future.addListener({
            connecting = false
            val c = try { future.get() } catch (_: Exception) { null }
            if (c == null) {
                pending.clear()
                PlayNotes.error.value = "Le lecteur n'a pas pu démarrer."
                return@addListener
            }
            controller = c
            c.addListener(listener)
            publish(c)
            val todo = ArrayList(pending)
            pending.clear()
            todo.forEach { it(c) }
        }, MoreExecutors.directExecutor())
    }

    private fun publish(p: Player) {
        val queue = (0 until p.mediaItemCount).map { Media.item(p.getMediaItemAt(it)) }
        out.value = PlayState(
            queue = queue,
            index = if (queue.isEmpty()) -1 else p.currentMediaItemIndex,
            playing = p.isPlaying,
            loading = p.playWhenReady && (p.playbackState == Player.STATE_BUFFERING || p.playbackState == Player.STATE_IDLE && PlayNotes.retrying.value),
        )
    }

    /** Remplace la file et joue à partir de `start`. */
    fun play(items: List<Item>, start: Int = 0) {
        if (items.isEmpty()) return
        PlayNotes.error.value = ""
        link { c ->
            c.setMediaItems(items.map { Media.of(it, locator) }, start.coerceIn(0, items.size - 1), C.TIME_UNSET)
            c.prepare()
            c.play()
        }
    }

    /** Place un morceau juste après celui qui joue. */
    fun playNext(item: Item) = link { c ->
        if (c.mediaItemCount == 0) play(listOf(item)) else c.addMediaItem(c.currentMediaItemIndex + 1, Media.of(item, locator))
    }

    /** Ajoute un morceau à la fin de la file. */
    fun enqueue(item: Item) = link { c ->
        if (c.mediaItemCount == 0) play(listOf(item)) else c.addMediaItem(Media.of(item, locator))
    }

    fun toggle() = link { c ->
        if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
            c.play()
        }
    }

    fun next() = link { c -> if (c.hasNextMediaItem()) c.seekToNextMediaItem() }

    fun previous() = link { c -> if (c.currentPosition > 4_000 && !PlayNotes.quick.value || !c.hasPreviousMediaItem()) c.seekTo(0) else c.seekToPreviousMediaItem() }

    fun jump(index: Int) = link { c ->
        if (index in 0 until c.mediaItemCount) {
            c.seekToDefaultPosition(index)
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    fun remove(index: Int) = link { c -> if (index in 0 until c.mediaItemCount) c.removeMediaItem(index) }

    fun seek(ms: Long) = link { c -> c.seekTo(ms) }

    /** (position, durée) en millisecondes ; durée 0 si inconnue. */
    fun progress(): Pair<Long, Long> {
        val c = controller ?: return 0L to 0L
        val total = c.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
        return c.currentPosition to total
    }

    fun release() {
        controller?.removeListener(listener)
        controller?.release()
        controller = null
    }
}
