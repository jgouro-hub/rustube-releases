package com.rustube.app.play

import android.content.Context
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import com.rustube.core.Item
import com.rustube.core.Outline
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Les ondes et les parties des morceaux. Le PC les a déjà calculées pour ce qu'il possède : elles arrivent par la
 * synchronisation. Pour le reste, le téléphone écoute lui-même la version la plus légère du son (1 à 2 Mo), avec le même
 * moteur, et ne garde que le dessin (moins de 1 Ko).
 */
class Waves(context: Context, private val locator: Locator, private val http: OkHttpClient, private val scope: CoroutineScope) {
    private val made = File(context.cacheDir, "ondes5").also { listOf("ondes2", "ondes3", "ondes4").forEach { old -> File(context.cacheDir, old).deleteRecursively() } }
    private val sent = File(context.filesDir, "ondes-pc")
    private val out = MutableStateFlow<Map<String, Outline>>(emptyMap())
    /** Ce que les PC ont envoyé, pas encore décodé. */
    @Volatile private var pc: Map<String, Pair<String, String>> = emptyMap()
    private val asked: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val failed = HashSet<String>()
    private val whole = HashSet<String>()
    private var job: Job? = null
    private var side: Job? = null
    private var doing = ""
    private var next: List<Item> = emptyList()

    /** Clé du morceau -> son dessin ; celui d'un morceau en cours d'écoute se remplit petit à petit. */
    val known: StateFlow<Map<String, Outline>> = out

    /** Change quand un PC a envoyé de nouvelles ondes : les lignes à l'écran redemandent la leur. */
    val version = MutableStateFlow(0)

    /** Au lancement : relit ce que les PC ont envoyé. */
    suspend fun load() = withContext(Dispatchers.IO) {
        pc = sent.listFiles().orEmpty().map { Outline.lines(it.readText()) }.fold(emptyMap()) { a, b -> a + b }
        asked.clear()
        version.value++
    }

    /** Le fichier d'un PC, plus récent que le précédent. */
    suspend fun receive(name: String, text: String) {
        withContext(Dispatchers.IO) {
            sent.mkdirs()
            val tmp = File(sent.parentFile, "ondes.tmp").apply { writeText(text) }
            if (!tmp.renameTo(File(sent, name))) throw IOException("Impossible d'enregistrer les ondes.")
        }
        load()
    }

    /** Une ligne s'affiche : montre son onde si elle est connue, sans rien télécharger. */
    fun look(item: Item) {
        val key = item.key
        if (key in out.value || !asked.add(key)) return
        scope.launch { withContext(Dispatchers.IO) { find(item) }?.let { show(key, it) } }
    }

    private fun find(item: Item): Outline? {
        pc[item.key]?.let { (wave, parts) -> Outline.read(wave, parts)?.let { return it } }
        val video = locator.known(item).ifEmpty { return null }
        val l = try { File(made, video).takeIf { it.isFile }?.readText()?.split('\t') } catch (_: IOException) { null } ?: return null
        return Outline.read(l[0], l.getOrElse(1) { "" })
    }

    private fun show(key: String, o: Outline, all: Boolean = true) {
        if (all) whole.add(key)
        out.update { it + (key to o) }
    }

    /** Un morceau joue : son onde d'abord, puis celles des suivants, pour qu'elles soient là quand on y arrive. */
    fun play(items: List<Item>) {
        next = items
        // un raté du réseau n'est pas définitif
        if (job?.isActive != true) items.firstOrNull()?.let { failed.remove(it.key) }
        if (job?.isActive == true && items.any { it.key == doing } && items.firstOrNull()?.let { it.key == doing || it.key in whole } == true) return
        job?.cancel()
        job = scope.launch {
            while (true) {
                val item = next.firstOrNull { it.key !in whole && it.key !in failed } ?: break
                doing = item.key
                val o = withContext(Dispatchers.IO) { find(item) ?: make(item) }
                if (o != null) show(item.key, o) else failed.add(item.key)
            }
            doing = ""
        }
    }

    /** Sa fiche est ouverte : son onde, quitte à l'écouter ici. Une seule à la fois. */
    fun want(item: Item) {
        side?.cancel()
        if (item.key in whole || item.key == doing) return
        side = scope.launch { withContext(Dispatchers.IO) { find(item) ?: make(item) }?.let { show(item.key, it) } }
    }

    private suspend fun make(item: Item): Outline? = try {
        val (wave, parts) = listen(item.key, fetch(locator.light(item)))
        coroutineContext.ensureActive()
        Outline.read(wave, parts)?.also {
            made.mkdirs()
            // les plus vieilles laissent la place
            made.listFiles()?.takeIf { it.size > 3000 }?.sortedBy { it.lastModified() }?.take(500)?.forEach { it.delete() }
            File(made, locator.known(item)).writeText("$wave\t$parts")
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    } catch (_: LinkageError) {
        null // téléphone sans moteur compilé pour lui : pas d'onde, mais la musique joue
    }

    /** Par morceaux de 1 Mo : YouTube bride les demandes d'un seul tenant à la vitesse de l'écoute. */
    private suspend fun fetch(url: String): ByteArray {
        val all = java.io.ByteArrayOutputStream()
        while (true) {
            coroutineContext.ensureActive()
            val from = all.size()
            val (body, total) = http.newCall(Request.Builder().url(url).header("User-Agent", PlaybackService.USER_AGENT).header("Range", "bytes=$from-${from + PIECE - 1}").build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("Son indisponible (${r.code}).")
                val total = r.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: r.body.contentLength()
                if (total > MAX) throw IOException("Trop long.")
                r.body.bytes() to if (r.code == 206) total else 0L
            }
            all.write(body)
            if (body.isEmpty() || all.size() >= total) return all.toByteArray()
        }
    }

    private class Memory(private val b: ByteArray) : MediaDataSource() {
        override fun getSize() = b.size.toLong()
        override fun close() = Unit
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= b.size) return -1
            val n = minOf(size, b.size - position.toInt())
            System.arraycopy(b, position.toInt(), buffer, offset, n)
            return n
        }
    }

    private suspend fun listen(key: String, sound: ByteArray): Pair<String, String> {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        var ear: Ear? = null
        try {
            ex.setDataSource(Memory(sound))
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: throw IOException("Pas de son.")
            val format = ex.getTrackFormat(track)
            val secs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1_000_000f else 0f
            ex.selectTrack(track)
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(format, null, null, 0)
            c.start()
            val info = MediaCodec.BufferInfo()
            var fed = false
            var shown = System.currentTimeMillis()
            while (true) {
                coroutineContext.ensureActive()
                while (!fed) {
                    val i = c.dequeueInputBuffer(0)
                    if (i < 0) break
                    val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                    if (n < 0) {
                        c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        fed = true
                    } else {
                        c.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                        ex.advance()
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5_000)
                if (o < 0) continue
                if (info.size > 0) {
                    val e = ear ?: c.outputFormat.let { Ear(it.getInteger(MediaFormat.KEY_CHANNEL_COUNT), it.getInteger(MediaFormat.KEY_SAMPLE_RATE)) }.also { ear = it }
                    e.hear(c.getOutputBuffer(o)!!, info.offset, info.size)
                    // l'onde se dessine pendant le calcul
                    if (secs > 0 && System.currentTimeMillis() - shown > 300) {
                        shown = System.currentTimeMillis()
                        Outline.read(e.soFar(secs))?.let { w -> withContext(Dispatchers.Main) { if (key !in whole) show(key, w, all = false) } }
                    }
                }
                c.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return ear?.done() ?: throw IOException("Pas de son.")
            }
        } finally {
            ear?.close()
            try { codec?.release() } catch (_: Exception) { }
            ex.release()
        }
    }

    private companion object {
        const val PIECE = 1 shl 20
        /** Un mix de plusieurs heures pèserait trop lourd sur le forfait. */
        const val MAX = 12L shl 20
    }
}
