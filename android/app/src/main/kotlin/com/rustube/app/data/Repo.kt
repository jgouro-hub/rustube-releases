package com.rustube.app.data

import android.content.SharedPreferences
import com.rustube.core.Edits
import com.rustube.core.Item
import com.rustube.core.Library
import com.rustube.core.Rec
import com.rustube.core.RecKey
import com.rustube.core.SyncFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap

/**
 * La mémoire de l'appli : les lignes de synchronisation, gardées dans la base du téléphone.
 * Tout geste (flamme, écouté, playlist) écrit une ligne ici d'abord ; le Drive suit quand il peut.
 */
class Repo(private val db: Db, private val prefs: SharedPreferences, scope: CoroutineScope) {
    private val lock = Mutex()
    private val all = MutableStateFlow<Map<RecKey, Rec>>(emptyMap())
    private val found = ConcurrentHashMap<String, String>()
    private val loaded = CompletableDeferred<Unit>()

    /** Appelé après chaque modification faite ici. */
    var onChange: () -> Unit = {}

    /** Le nom de cet appareil : 16 chiffres hexadécimaux tirés une fois pour toutes. */
    val device: String = prefs.getString("device", null) ?: SyncFile.newDevice().also { prefs.edit().putString("device", it).apply() }

    private val edits = Edits(device)

    val known: StateFlow<Map<RecKey, Rec>> = all
    val library: StateFlow<Library> = all.map { l -> Library(l).apply { all.size; artists.size } } // rangée ici plutôt que sur le fil de l'écran
        .flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.Eagerly, Library.EMPTY)

    suspend fun load() {
        val map = HashMap<RecKey, Rec>()
        for (row in db.records().all()) {
            val raw = try { Json.parseToJsonElement(row.raw) as? JsonObject } catch (_: Exception) { null } ?: continue
            map[RecKey(row.k, row.id)] = Rec(row.k, row.id, row.t, row.device, row.gone, raw)
        }
        for (v in db.videos().all()) found[v.track] = v.video
        lock.withLock { all.value = map + all.value }
        loaded.complete(Unit)
    }

    private val again = MutableStateFlow(com.rustube.core.Recents.read(prefs.getString("joues", "") ?: ""))
    private val lists = MutableStateFlow(prefs.all.filterKeys { it.startsWith("liste:") }.mapNotNull { (k, v) -> (v as? Long)?.let { k.removePrefix("liste:") to it } }.toMap())

    /** Les derniers morceaux joués sur ce téléphone, le plus récent d'abord. */
    val played: StateFlow<List<Item>> = again
    /** Quand chaque playlist a été lue ici pour la dernière fois. */
    val playedLists: StateFlow<Map<String, Long>> = lists

    fun notePlay(item: Item) {
        again.value = com.rustube.core.Recents.push(again.value, complete(item), Item::key)
        prefs.edit().putString("joues", com.rustube.core.Recents.write(again.value)).apply()
    }

    fun noteList(id: String) {
        val now = System.currentTimeMillis()
        lists.value = lists.value + (id to now)
        prefs.edit().putLong("liste:$id", now).apply()
    }

    /** Le mode Selecta s'ouvre en écoute rapide. */
    var quick: Boolean
        get() = prefs.getBoolean("rapide", false)
        set(on) = prefs.edit().putBoolean("rapide", on).apply()

    /** Attend que la base soit lue. */
    suspend fun ready() = loaded.await()

    private fun row(r: Rec) = RecordRow(r.k, r.id, r.t, r.by, r.gone, r.raw.toString())

    /** Applique un geste ; `false` s'il n'y avait rien à changer. Peut lever `Refused`. */
    private suspend fun change(make: (Map<RecKey, Rec>) -> Rec?): Boolean {
        ready()
        lock.withLock {
            val r = make(all.value) ?: return false
            db.records().put(listOf(row(r)))
            all.value = all.value + (r.key to r)
        }
        onChange()
        return true
    }

    suspend fun toggleFlame(item: Item) = change { edits.toggleFlame(it, item) }

    suspend fun markHeard(key: String) = change { edits.markHeard(it, key) }

    suspend fun unmarkHeard(key: String) = change { edits.unmarkHeard(it, key) }

    /** Crée une playlist et renvoie son identifiant. Lève `Refused` si le nom ne convient pas ou existe déjà. */
    suspend fun createPlaylist(name: String, dir: String = ""): String {
        var id = ""
        change { known -> edits.createPlaylist(known, name, dir).also { id = it.id } }
        return id
    }

    suspend fun addToPlaylist(id: String, item: Item) = change { edits.addToPlaylist(it, id, item) }

    suspend fun removeFromPlaylist(id: String, key: String) = change { edits.removeFromPlaylist(it, id, key) }

    suspend fun setHome(artist: String, dir: String) = change { edits.setHome(it, artist, dir) }

    /** Met un morceau dans la file de téléchargement du PC. Lève `Refused` sans identifiant YouTube. */
    suspend fun wish(item: Item, dir: String, of: String = "") = change { edits.wish(it, item, dir, of) }

    suspend fun move(key: String, dir: String) = change { edits.move(it, key, dir) }

    suspend fun moveArtist(artist: String, dir: String) = change { edits.moveArtist(it, artist, dir) }

    suspend fun unwish(key: String) = change { edits.unwish(it, key) }

    /** Enregistre ce que la synchronisation a appris : une ligne n'entre que si elle l'emporte encore. */
    suspend fun absorb(news: List<Rec>) {
        if (news.isEmpty()) return
        ready()
        lock.withLock {
            val now = all.value
            val win = news.filter { r -> now[r.key]?.let { r.beats(it) } != false }
            if (win.isEmpty()) return
            db.records().put(win.map(::row))
            all.value = now + win.associateBy { it.key }
        }
    }

    /** L'identifiant YouTube connu pour un morceau, sinon vide. */
    fun videoOf(key: String): String = library.value.videoOf(key).ifEmpty { found[key] ?: "" }

    /** Retient l'identifiant trouvé pour un morceau qui n'en avait pas. */
    suspend fun remember(key: String, video: String) {
        if (video.isEmpty() || found.put(key, video) == video) return
        db.videos().put(VideoRow(key, video))
    }

    /** Le morceau, avec l'identifiant YouTube qu'on lui connaît. */
    fun complete(item: Item): Item = if (item.video.isNotEmpty()) item else item.copy(video = videoOf(item.key))
}
