package com.rustube.app.play

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import com.rustube.core.Item
import com.rustube.core.WaveMaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

/**
 * Les formes d'onde. Le son est relu une fois dans sa version la plus légère (environ 1 Mo), et seul le dessin est gardé
 * (moins de 1 Ko) dans le cache du téléphone.
 */
class Waves(context: Context, private val locator: Locator, private val scope: CoroutineScope) {
    private val dir = File(context.cacheDir, "ondes")
    private val out = MutableStateFlow<Map<String, ByteArray>>(emptyMap())
    private val failed = HashSet<String>()
    private var job: Job? = null
    private var doing = ""

    /** Clé du morceau -> son onde. */
    val known: StateFlow<Map<String, ByteArray>> = out

    /** Montre l'onde du morceau si elle est déjà connue ; `make` : il joue, on peut la calculer. */
    fun ask(item: Item, make: Boolean) {
        val key = item.key
        if (key in out.value || key in failed || doing == key && job?.isActive == true) return
        job?.cancel()
        doing = key
        job = scope.launch {
            val wave = withContext(Dispatchers.IO) {
                val file = locator.known(item).takeIf { it.isNotEmpty() }?.let { File(dir, it) }
                file?.takeIf { it.length() == WaveMaker.COLUMNS * 2L }?.readBytes() ?: if (make) build(item) else null
            }
            if (wave != null) out.value = (out.value.entries.toList().takeLast(40).associate { it.key to it.value }) + (key to wave)
            else if (make) failed.add(key)
            doing = ""
        }
    }

    private suspend fun build(item: Item): ByteArray? = try {
        val wave = decode(locator.light(item))
        coroutineContext.ensureActive()
        if (wave.isEmpty()) null else {
            dir.mkdirs()
            // les plus vieilles laissent la place
            dir.listFiles()?.takeIf { it.size > 2000 }?.sortedBy { it.lastModified() }?.take(500)?.forEach { it.delete() }
            File(dir, locator.known(item)).writeBytes(wave)
            wave
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun decode(url: String): ByteArray {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(url, mapOf("User-Agent" to PlaybackService.USER_AGENT))
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return ByteArray(0)
            val format = ex.getTrackFormat(track)
            // un mix d'une heure pèserait trop lourd sur le forfait
            if (format.containsKey(MediaFormat.KEY_DURATION) && format.getLong(MediaFormat.KEY_DURATION) > 20 * 60_000_000L) return ByteArray(0)
            ex.selectTrack(track)
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(format, null, null, 0)
            c.start()
            val info = MediaCodec.BufferInfo()
            var maker: WaveMaker? = null
            var fed = false
            while (true) {
                coroutineContext.ensureActive()
                if (!fed) {
                    val i = c.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fed = true
                        } else {
                            c.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5_000)
                if (o < 0) continue
                if (info.size > 0) {
                    val m = maker ?: c.outputFormat.let { WaveMaker(it.getInteger(MediaFormat.KEY_CHANNEL_COUNT), it.getInteger(MediaFormat.KEY_SAMPLE_RATE)) }.also { maker = it }
                    val pcm = c.getOutputBuffer(o)!!.apply { position(info.offset); limit(info.offset + info.size) }.order(ByteOrder.nativeOrder()).asShortBuffer()
                    while (pcm.hasRemaining()) m.add(pcm.get() / 32768f)
                }
                c.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return maker?.done() ?: ByteArray(0)
            }
        } finally {
            try { codec?.release() } catch (_: Exception) { }
            ex.release()
        }
    }
}
