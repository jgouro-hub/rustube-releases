package com.rustube.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Genre et identifiant d'une ligne. */
data class RecKey(val k: String, val id: String) : Comparable<RecKey> {
    override fun compareTo(other: RecKey): Int = Texts.compare(k, other.k).let { if (it != 0) it else Texts.compare(id, other.id) }
}

/**
 * Une ligne du format de synchronisation (docs/synchro.md du PC) : la dernière version connue d'une chose.
 * `raw` est la ligne entière telle qu'elle a été lue : ce que cette version ne comprend pas y reste, et repart tel quel.
 */
data class Rec(val k: String, val id: String, val t: Long, val by: String, val gone: Boolean, val raw: JsonObject) {
    val key: RecKey get() = RecKey(k, id)

    /** Le contenu ; vide pour une ligne supprimée ou d'un genre dont le contenu n'est pas un objet. */
    val d: JsonObject get() = if (gone) EMPTY else raw["d"] as? JsonObject ?: EMPTY

    /** La plus grande date gagne ; à égalité, le plus grand appareil (ordre des textes). */
    fun beats(other: Rec): Boolean = t > other.t || t == other.t && Texts.compare(by, other.by) > 0

    fun text(field: String): String = (d[field] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""

    fun flag(field: String): Boolean = (d[field] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull == true

    companion object {
        private val EMPTY = JsonObject(emptyMap())
        private val OURS = setOf("k", "id", "t", "by", "gone", "d")

        /** Une ligne écrite par cet appareil. `old` : ce qu'on savait, dont on garde les champs inconnus. */
        fun made(k: String, id: String, t: Long, by: String, d: JsonObject?, old: Rec? = null): Rec {
            val raw = buildJsonObject {
                put("k", k)
                put("id", id)
                put("t", t)
                put("by", by)
                if (d == null) put("gone", true) else put("d", d)
                old?.raw?.forEach { (name, v) -> if (name !in OURS) put(name, v) }
            }
            return Rec(k, id, t, by, d == null, raw)
        }

        /** Lit une ligne ; `null` si elle est abîmée (comme le PC, elle est alors ignorée). */
        fun read(e: JsonElement): Rec? {
            val o = e as? JsonObject ?: return null
            fun s(name: String) = (o[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val t = (o["t"] as? JsonPrimitive)?.takeIf { !it.isString }?.let { it.content.toLongOrNull() ?: it.content.toDoubleOrNull()?.takeIf { x -> x.isFinite() }?.toLong() } ?: return null
            val gone = (o["gone"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull == true
            if (!gone && o["d"] == null) return null
            return Rec(s("k") ?: return null, s("id") ?: return null, t, s("by") ?: return null, gone, o)
        }
    }
}

/** Comparaison des textes comme le PC : par caractère Unicode entier (l'ordre des octets UTF-8). */
object Texts {
    fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val x = a.codePointAt(i)
            val y = b.codePointAt(j)
            if (x != y) return x.compareTo(y)
            i += Character.charCount(x)
            j += Character.charCount(y)
        }
        return (a.length - i).compareTo(b.length - j)
    }
}

/** Le fichier d'un appareil : `rustube-<appareil>.json`. */
object SyncFile {
    const val VERSION = 1
    private val NAME = Regex("rustube-([0-9a-f]{16})\\.json")
    private val json = Json { isLenient = false }

    fun name(device: String): String = "rustube-$device.json"

    /** L'appareil d'un nom de fichier ; `null` si ce n'est pas un fichier de synchronisation. */
    fun device(name: String): String? = NAME.matchEntire(name)?.groupValues?.get(1)

    /** 16 chiffres hexadécimaux tirés au hasard. */
    fun newDevice(random: java.util.Random = java.security.SecureRandom()): String {
        val b = ByteArray(8).also { random.nextBytes(it) }
        return b.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    /** Les lignes d'un fichier ; `null` s'il est illisible ou écrit par une version plus récente (il est alors ignoré, jamais effacé). */
    fun parse(text: String): List<Rec>? {
        val root = try { json.parseToJsonElement(text) as? JsonObject } catch (_: Exception) { null } ?: return null
        val v = (root["v"] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toDoubleOrNull() ?: return null
        if (v != VERSION.toDouble()) return null
        val records = root["records"] as? JsonArray ?: return null
        return records.mapNotNull { Rec.read(it) }
    }

    /** Tout ce que cet appareil connaît, dans un ordre stable. */
    fun write(device: String, known: Collection<Rec>): String {
        val root = buildJsonObject {
            put("v", VERSION)
            put("device", device)
            put("records", JsonArray(known.sortedBy { it.key }.map { it.raw }))
        }
        return root.toString()
    }
}

/** Les règles de fusion et de modification. Rien ici ne touche au réseau ni à la base. */
object Merge {
    /**
     * Parmi `from` (les lignes lues chez les autres), celles qui l'emportent sur ce qu'on savait.
     * Par (`k`, `id`) : la plus grande date, puis le plus grand appareil.
     */
    fun news(known: Map<RecKey, Rec>, from: Iterable<Rec>): List<Rec> {
        val best = HashMap<RecKey, Rec>()
        for (r in from) {
            val old = best[r.key] ?: known[r.key]
            if (old == null || r.beats(old)) best[r.key] = r
        }
        return best.values.sortedBy { it.key }
    }

    /** La date d'une modification faite ici : `max(maintenant, date connue + 1)`. */
    fun stamp(old: Rec?, now: Long): Long = if (old == null) now else maxOf(now, old.t + 1)

    /**
     * Modifie ou crée une chose sur cet appareil. `set` : les champs que cette version connaît ;
     * les autres champs de l'ancien contenu sont gardés.
     */
    fun put(old: Rec?, k: String, id: String, set: JsonObject, now: Long, me: String): Rec {
        val d = buildJsonObject {
            set.forEach { (name, v) -> put(name, v) }
            if (old != null && !old.gone) old.d.forEach { (name, v) -> if (name !in set) put(name, v) }
        }
        return Rec.made(k, id, stamp(old, now), me, d, old)
    }

    /** Supprime : une ligne `gone`, jamais un oubli. */
    fun remove(old: Rec, now: Long, me: String): Rec = Rec.made(old.k, old.id, stamp(old, now), me, null, old)
}

/** Ce qu'il faut retenir d'une synchronisation à l'autre. */
data class SyncState(
    /** Identifiant, dans le Drive, du fichier de cet appareil ; vide s'il n'est pas encore créé. */
    val fileId: String = "",
    /** Empreinte du dernier contenu envoyé. */
    val sent: String = "",
)

data class SyncOutcome(
    /** Les lignes des autres appareils qui l'emportent : à enregistrer. */
    val news: List<Rec>,
    val state: SyncState,
    /** Fichiers des autres appareils lus, et fichiers ignorés (illisibles ou trop récents). */
    val read: Int,
    val skipped: Int,
    val uploaded: Boolean,
    /** Les fichiers d'ondes préparés par les PC ; vide sans relecture. */
    val waves: List<CloudFile> = emptyList(),
)

/**
 * Une synchronisation : lit les fichiers des autres appareils, puis écrit le sien s'il a changé.
 * Un appareil n'écrit que son fichier ; il n'efface jamais rien.
 */
class SyncEngine(private val cloud: CloudFiles, private val device: String) {
    /**
     * @param known tout ce que cet appareil connaît
     * @param pull `false` : envoyer seulement (après une modification locale), sans relire les autres
     */
    fun run(known: Map<RecKey, Rec>, state: SyncState, pull: Boolean = true): SyncOutcome {
        var news = emptyList<Rec>()
        var read = 0
        var skipped = 0
        var fileId = state.fileId
        var waves = emptyList<CloudFile>()
        if (pull || fileId.isEmpty()) {
            val everything = cloud.list()
            waves = everything.filter { WaveFile.ours(it.name) }
            val files = everything.filter { SyncFile.device(it.name) != null }
            val mine = files.filter { it.name == SyncFile.name(device) }.sortedBy { it.id }
            // le fichier déjà connu reste le nôtre ; sinon le premier de ce nom
            fileId = mine.firstOrNull { it.id == fileId }?.id ?: mine.firstOrNull()?.id ?: ""
            if (pull) {
                val all = ArrayList<Rec>()
                for (f in files) {
                    // notre propre fichier ne nous apprend rien, sauf si la base du téléphone a été perdue
                    if (f.id == fileId && state.fileId == fileId && known.isNotEmpty()) continue
                    val text = try { cloud.read(f.id) } catch (_: CloudMissing) { continue }
                    val recs = SyncFile.parse(text)
                    if (recs == null) skipped++ else { read++; all.addAll(recs) }
                }
                news = Merge.news(known, all)
            }
        }
        val merged = if (news.isEmpty()) known.values else HashMap(known).apply { news.forEach { put(it.key, it) } }.values
        val text = SyncFile.write(device, merged)
        val print = fingerprint(text)
        var uploaded = false
        if (fileId.isEmpty()) {
            fileId = cloud.create(SyncFile.name(device), text)
            uploaded = true
        } else if (print != state.sent) {
            try {
                cloud.update(fileId, text)
            } catch (_: CloudMissing) {
                fileId = cloud.create(SyncFile.name(device), text)
            }
            uploaded = true
        }
        return SyncOutcome(news, SyncState(fileId, print), read, skipped, uploaded, waves)
    }

    companion object {
        fun fingerprint(text: String): String =
            java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}

/** Petits outils pour bâtir un contenu. */
object Fields {
    fun of(vararg pairs: Pair<String, Any?>): JsonObject = buildJsonObject {
        for ((name, v) in pairs) when (v) {
            null -> put(name, JsonNull)
            is String -> put(name, v)
            is Boolean -> put(name, v)
            is Number -> put(name, v)
            is JsonElement -> put(name, v)
            else -> put(name, v.toString())
        }
    }
}
