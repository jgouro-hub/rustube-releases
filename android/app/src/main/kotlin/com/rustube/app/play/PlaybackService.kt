package com.rustube.app.play

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.rustube.app.Graph
import com.rustube.app.graph
import com.rustube.app.ui.MainActivity
import com.rustube.core.Follow
import com.rustube.core.Item
import com.rustube.core.StreamFail
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Un morceau, tel que le lecteur le transporte. */
object Media {
    private const val VIDEO = "video"
    private const val DURATION = "duration"

    fun of(item: Item, locator: Locator): MediaItem {
        val extras = Bundle().apply {
            putString(VIDEO, item.video)
            putString(DURATION, item.duration)
        }
        val meta = MediaMetadata.Builder().setTitle(item.title).setArtist(item.artist).setExtras(extras)
        if (item.video.isNotEmpty()) meta.setArtworkUri(Uri.parse(cover(item.video)))
        return MediaItem.Builder()
            .setMediaId(item.key)
            .setUri(locator.uri(item))
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(locator.uri(item)).build())
            .setMediaMetadata(meta.build())
            .build()
    }

    fun item(m: MediaItem): Item {
        val e = m.mediaMetadata.extras
        return Item(m.mediaMetadata.artist?.toString() ?: "", m.mediaMetadata.title?.toString() ?: "", e?.getString(VIDEO) ?: "", e?.getString(DURATION) ?: "")
    }

    /** La pochette d'une vidéo. */
    fun cover(video: String): String = "https://i.ytimg.com/vi/$video/hqdefault.jpg"

    /** La même en pleine largeur ; toutes les vidéos ne l'ont pas. */
    fun wide(video: String): String = "https://i.ytimg.com/vi/$video/maxresdefault.jpg"

    /** La même, en petit, pour les listes. */
    fun thumb(video: String): String = "https://i.ytimg.com/vi/$video/mqdefault.jpg"
}

/** Ce que le lecteur a à dire à l'écran, en plus de ce que Media3 transmet déjà. */
object PlayNotes {
    /** Phrase à montrer quand un morceau ne passe pas ; vide sinon. */
    val error = MutableStateFlow("")
}

/**
 * Le lecteur. Il vit dans un service : la musique continue écran éteint, avec sa notification et les commandes de
 * l'écran verrouillé. Il ne lit que des flux : rien n'est téléchargé sur le téléphone.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private lateinit var g: Graph

    /** Dernier morceau pour lequel la suite a été demandée. */
    private var asked = ""
    /** Morceau en cours déjà compté comme écouté. */
    private var heard = ""
    private var failures = 0

    override fun onCreate() {
        super.onCreate()
        g = graph
        // l'adresse du son est demandée au dernier moment, sur le fil qui charge
        val resolving = ResolvingDataSource.Factory(
            DefaultDataSource.Factory(this, DefaultHttpDataSource.Factory().setUserAgent(USER_AGENT).setAllowCrossProtocolRedirects(true)),
        ) { spec: DataSpec ->
            if (spec.uri.scheme == Locator.SCHEME) spec.withUri(g.locator.stream(g.locator.item(spec.uri))) else spec
        }
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolving))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(listener)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(open).setCallback(callback).build()
        scope.launch { watch() }
    }

    private val callback = object : MediaSession.Callback {
        /** Les morceaux arrivent de l'écran sans leur adresse : on la leur rend. */
        override fun onAddMediaItems(mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>): ListenableFuture<MutableList<MediaItem>> {
            val ready = mediaItems.map { m -> m.requestMetadata.mediaUri?.let { m.buildUpon().setUri(it).build() } ?: m }.toMutableList()
            return Futures.immediateFuture(ready)
        }
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            heard = ""
            follow()
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = follow()

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                failures = 0
                PlayNotes.error.value = ""
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val fail = generateSequence(error as Throwable?) { it.cause }.filterIsInstance<PlayFailed>().firstOrNull()
            val current = player.currentMediaItem?.let(Media::item)
            if (fail == null && current != null) {
                // l'adresse du son a peut-être expiré : on la redemandera au prochain essai
                val video = current.video.ifEmpty { g.repo.videoOf(current.key) }
                if (video.isNotEmpty()) g.locator.forget(video)
            }
            val what = current?.title?.let { "« $it » : " } ?: ""
            PlayNotes.error.value = what + (fail?.message ?: "la lecture a échoué. Vérifie le réseau.")
            failures++
            // YouTube refuse l'appareil, ou plus de réseau : inutile d'essayer les titres suivants
            val hopeless = fail?.why == StreamFail.BLOCKED || fail?.why == StreamFail.OFFLINE || fail == null
            if (!hopeless && failures < 3 && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
        }
    }

    /** Quand le dernier morceau de la file joue, demande ce qui lui ressemble et l'ajoute à la suite. */
    private fun follow() {
        val count = player.mediaItemCount
        if (count == 0 || player.currentMediaItemIndex != count - 1) return
        val last = player.currentMediaItem ?: return
        if (last.mediaId == asked) return
        asked = last.mediaId
        val queue = (0 until count).map { Media.item(player.getMediaItemAt(it)) }
        val seed = Media.item(last)
        scope.launch {
            val radio = withContext(Dispatchers.IO) {
                try {
                    val video = g.locator.video(seed)
                    g.music.radio(video).filter { it.id != video }.map { Item.of(it) }
                } catch (_: Exception) {
                    emptyList()
                }
            }
            val lib = g.repo.library.value
            val next = Follow.next(queue, radio, (lib.flames + lib.tracks).map(g.repo::complete), System.nanoTime())
            // la file a pu changer entre-temps : on n'ajoute que si ce morceau est toujours le dernier
            if (next.isNotEmpty() && player.mediaItemCount > 0 && player.getMediaItemAt(player.mediaItemCount - 1).mediaId == seed.key) {
                player.addMediaItems(next.map { Media.of(it, g.locator) })
            } else if (next.isEmpty()) {
                asked = ""
            }
        }
    }

    /** Un morceau joué assez longtemps est « écouté ». */
    private suspend fun watch() {
        while (scope.isActive) {
            delay(3_000)
            val item = player.currentMediaItem ?: continue
            if (!player.isPlaying || item.mediaId == heard) continue
            val total = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
            if (Follow.heard(player.currentPosition, total)) {
                heard = item.mediaId
                // au passage, on retient la vidéo trouvée pour ce morceau
                g.repo.markHeard(item.mediaId)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** L'appli est balayée des applis récentes : on s'arrête, sauf si la musique joue. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED) stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        session?.release()
        session = null
        player.release()
        super.onDestroy()
    }

    companion object {
        const val USER_AGENT = "Mozilla/5.0 (Android) rustube-android/1.0"
    }
}
