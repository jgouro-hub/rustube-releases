package com.rustube.app.play

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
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
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.rustube.app.Graph
import com.rustube.app.graph
import com.rustube.app.ui.MainActivity
import com.rustube.core.Follow
import com.rustube.core.Durations
import com.rustube.core.Item
import com.rustube.core.Retry
import com.rustube.core.StreamFail
import com.rustube.core.Taste
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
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
    /** Un morceau n'est pas parti, il va être redemandé. */
    val retrying = MutableStateFlow(false)
    /** Écoute rapide : trente secondes de chaque morceau, autour de son drop. */
    val quick = MutableStateFlow(false)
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
    /** Morceaux passés d'affilée sans rien jouer. */
    private var failures = 0
    /** Essais déjà refaits pour le morceau en cours. */
    private var tries = 0
    /** Tours de [watch] joués sans arrêt. */
    private var steady = 0
    private var retry: Job? = null
    /** Écoute rapide : l'extrait du morceau en cours est choisi ; où il a commencé (0 : morceau entier), où il finit. */
    private var aimed = false
    private var from = 0L
    private var since = 0L
    private var until = 0L
    private val awake by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rustube:essai").apply { setReferenceCounted(false) }
    }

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
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolving).setLoadErrorHandlingPolicy(patience))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(listener)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(open).setCallback(callback).build()
        scope.launch { watch() }
        scope.launch {
            PlayNotes.quick.collectLatest { on ->
                aimed = false
                player.volume = 1f
                if (on) while (true) {
                    skim()
                    delay(100)
                }
            }
        }
    }

    /** Un refus revient tout de suite ici, pour que [Retry] décide seul ; les petites coupures restent au lecteur. */
    private val patience = object : DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val ours = generateSequence(info.exception as Throwable?) { it.cause }.take(10).any { it is PlayFailed || it is HttpDataSource.InvalidResponseCodeException }
            return if (ours) C.TIME_UNSET else super.getRetryDelayMsFor(info)
        }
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
            tries = 0
            steady = 0
            aimed = false
            from = 0
            follow()
            if (PlayNotes.quick.value) skim()
        }

        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            // on a choisi un autre endroit : trente secondes à partir de là
            if (reason == Player.DISCONTINUITY_REASON_SEEK && aimed && old.mediaItemIndex == new.mediaItemIndex) {
                since = new.positionMs
                until = new.positionMs + Taste.LENGTH
            }
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = follow()

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                failures = 0
                PlayNotes.error.value = ""
            }
        }

        override fun onPlaybackStateChanged(state: Int) {
            // relancé, par nous ou à la main : l'attente n'a plus lieu d'être
            if (state != Player.STATE_IDLE) calm()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady) calm()
        }

        override fun onPlayerError(error: PlaybackException) {
            val causes = generateSequence(error as Throwable?) { it.cause }.take(10).toList()
            val fail = causes.filterIsInstance<PlayFailed>().firstOrNull()
            val current = player.currentMediaItem?.let(Media::item)
            if (fail == null && current != null) {
                // l'adresse du son a peut-être expiré : on la redemandera au prochain essai
                val video = current.video.ifEmpty { g.repo.videoOf(current.key) }
                if (video.isNotEmpty()) g.locator.forget(video)
            }
            val why = when {
                fail != null -> fail.why
                causes.any { it is HttpDataSource.InvalidResponseCodeException } -> StreamFail.FLAKY
                causes.any { it is HttpDataSource.HttpDataSourceException } -> StreamFail.OFFLINE
                else -> StreamFail.FLAKY
            }
            val step = Retry.next(why, tries, failures, player.hasNextMediaItem())
            if (step is Retry.Again && player.playWhenReady) {
                tries++
                again(step.ms)
                return
            }
            tries = 0
            val what = current?.title?.let { "« $it » : " } ?: ""
            PlayNotes.error.value = what + (fail?.message ?: "la lecture a échoué. Vérifie le réseau.")
            if (step == Retry.Skip && player.playWhenReady) {
                failures++
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
        }
    }

    /** Un pas de l'écoute rapide : se placer avant le drop, puis passer au suivant quand l'extrait est fini. */
    private fun skim() {
        val item = player.currentMediaItem?.let(Media::item) ?: return
        val pos = player.currentPosition
        if (!aimed) {
            val total = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: (Durations.seconds(item.duration) * 1000)
            // durée pas encore connue : elle arrive avec le son
            if (total <= 0) return
            val start = Taste.start(total, g.waves.known.value[item.key]?.nextDrop(0f)?.from)
            aimed = true
            since = pos
            until = pos + Taste.LENGTH
            // déjà plus loin : on garde sa place
            if (pos < start) {
                from = start
                player.seekTo(start)
            }
            prepareNext()
            return
        }
        val more = player.hasNextMediaItem()
        player.volume = Taste.volume(pos, since, until, more)
        if (more && player.isPlaying && pos >= until) player.seekToNextMediaItem()
    }

    /** Les ondes des suivants, pour connaître leur drop avant d'y arriver ; même écran éteint. */
    private fun prepareNext() {
        val at = player.currentMediaItemIndex
        g.waves.play((at until minOf(at + 3, player.mediaItemCount)).map { Media.item(player.getMediaItemAt(it)) })
    }

    /** Reprend le même morceau, au même endroit, après un temps. Le téléphone reste éveillé jusque-là. */
    private fun again(ms: Long) {
        calm()
        PlayNotes.retrying.value = true
        awake.acquire(ms + 5_000)
        retry = scope.launch {
            delay(ms)
            retry = null
            if (player.playbackState == Player.STATE_IDLE && player.playWhenReady) player.prepare() else calm()
        }
    }

    private fun calm() {
        retry?.cancel()
        retry = null
        PlayNotes.retrying.value = false
        if (awake.isHeld) awake.release()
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
            // le morceau tient depuis un moment : il a de nouveau droit à tous ses essais
            steady = if (player.isPlaying) steady + 1 else 0
            if (steady >= 5) tries = 0
            val item = player.currentMediaItem ?: continue
            if (!player.isPlaying || item.mediaId == heard) continue
            val total = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
            // un extrait compte à partir de son début, pas de celui du morceau
            if (Follow.heard(player.currentPosition - from, total)) {
                heard = item.mediaId
                g.repo.notePlay(Media.item(item))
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
        calm()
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
