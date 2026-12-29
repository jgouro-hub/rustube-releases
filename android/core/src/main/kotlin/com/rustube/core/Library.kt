package com.rustube.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Les genres de lignes que cette version comprend. Les autres (`style`, `map`, ceux à venir) sont gardés sans être lus. */
object Kinds {
    const val FLAME = "flame"
    const val PLAYLIST = "playlist"
    const val HEARD = "heard"
    const val TRACK = "track"
    /** Le genre d'un artiste : le dossier du PC où vont ses morceaux. */
    const val HOME = "home"
    /** Un genre : un dossier de premier niveau de la bibliothèque du PC. */
    const val GENRE = "genre"
    /** Un morceau rangé ailleurs que dans le genre de son artiste. */
    const val PLACE = "place"
    /** Un morceau que le PC doit télécharger. */
    const val WISH = "wish"
    /** Un morceau, ou tout un artiste, que le PC doit ranger dans un autre genre. */
    const val MOVE = "move"
}

/** Un morceau tel que l'appli le montre : d'où qu'il vienne (recherche, flamme, playlist, téléchargé sur le PC). */
data class Item(
    val artist: String,
    val title: String,
    /** Identifiant YouTube ; vide s'il est inconnu (on le cherche au moment d'écouter). */
    val video: String = "",
    /** « 3:42 », vide si inconnue. */
    val duration: String = "",
    /** Date de la ligne d'où il vient, en millisecondes ; 0 pour un résultat de recherche. */
    val at: Long = 0,
) {
    val key: String get() = Keys.trackKey(artist, title)

    companion object {
        fun of(s: Song) = Item(s.artist, s.title, s.id, s.duration)
    }
}

data class Playlist(val id: String, val name: String, val dir: String, val tracks: List<Item>, val at: Long)

/** Un artiste de la bibliothèque et ses morceaux. */
data class Shelf(val key: String, val name: String, val tracks: List<Item>)

/** Tout ce que l'appli montre, tiré des lignes connues. */
class Library(known: Map<RecKey, Rec>) {
    /** Bangers : les morceaux flammés, le plus récent d'abord. */
    val flames: List<Item>
    val lit: Set<String>
    val heard: Set<String>
    val playlists: List<Playlist>
    /** Les morceaux téléchargés sur un autre appareil, le plus récent d'abord. */
    val tracks: List<Item>
    /** Les genres (dossiers de premier niveau du PC), par nom. */
    val genres: List<String>
    /** Ce que le PC doit télécharger, le plus récent d'abord. */
    val wishes: List<Item>
    private val homes = HashMap<String, String>()
    private val places = HashMap<String, String>()
    /** Rangements demandés, pas encore faits par le PC : par morceau, et par artiste. */
    private val moves = HashMap<String, String>()
    private val movedArtists = HashMap<String, String>()
    private val wishDirs = HashMap<String, String>()
    private val videos = HashMap<String, String>()

    init {
        val f = ArrayList<Item>()
        val h = HashSet<String>()
        val p = ArrayList<Playlist>()
        val t = ArrayList<Item>()
        val on = HashSet<String>()
        val g = ArrayList<String>()
        val w = ArrayList<Item>()
        for (r in known.values) {
            if (r.gone) continue
            when (r.k) {
                Kinds.FLAME -> {
                    note(r.id, r.text("video"))
                    if (r.flag("on")) {
                        on.add(r.id)
                        f.add(Item(r.text("artist"), r.text("title"), r.text("video"), at = r.t))
                    }
                }
                Kinds.HEARD -> h.add(r.id)
                Kinds.HOME -> if (r.text("dir").isNotEmpty()) homes[r.id] = r.text("dir")
                Kinds.PLACE -> if (r.text("dir").isNotEmpty()) places[r.id] = r.text("dir")
                Kinds.MOVE -> if (r.text("dir").isNotEmpty()) (if (r.text("artist").isEmpty()) moves else movedArtists)[r.id] = r.text("dir")
                Kinds.GENRE -> if (r.text("name").isNotEmpty()) g.add(r.text("name"))
                Kinds.WISH -> {
                    note(r.id, r.text("video"))
                    if (r.text("dir").isNotEmpty()) wishDirs[r.id] = r.text("dir")
                    w.add(Item(r.text("artist"), r.text("title"), r.text("video"), r.text("duration"), r.t))
                }
                Kinds.TRACK -> {
                    note(r.id, r.text("video"))
                    t.add(Item(r.text("artist"), r.text("title"), r.text("video"), Durations.show(number(r.d["duration"])), r.t))
                }
                Kinds.PLAYLIST -> {
                    val list = (r.d["tracks"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { e ->
                        Item(str(e["artist"]), str(e["title"]), str(e["video"]), str(e["duration"]), r.t).also { note(it.key, it.video) }
                    }
                    p.add(Playlist(r.id, r.text("name").ifEmpty { r.id.substringAfterLast('/') }, r.text("dir"), list, r.t))
                }
            }
        }
        flames = f.sortedWith(compareByDescending<Item> { it.at }.thenBy { it.key })
        lit = on
        heard = h
        playlists = p.sortedWith(compareBy<Playlist> { it.name.lowercase() }.thenBy { it.id })
        tracks = t.sortedWith(compareByDescending<Item> { it.at }.thenBy { it.key })
        genres = g.sortedBy { it.lowercase() }
        wishes = w.sortedWith(compareByDescending<Item> { it.at }.thenBy { it.key })
    }

    private val had: Set<String> = tracks.mapTo(HashSet()) { it.key }
    private val wished: Set<String> = wishes.mapTo(HashSet()) { it.key }

    /** Déjà sur le PC. */
    fun isHad(item: Item): Boolean = item.key in had

    /** Le PC doit le télécharger. */
    fun isWished(item: Item): Boolean = item.key in wished

    /** Le dossier d'un artiste sur le PC (« Tribe », ou « Dub/Vinyles ») ; vide s'il n'en a pas. */
    fun homeOf(artist: String): String = Keys.splitArtists(artist).firstNotNullOfOrNull { homes[Keys.norm(it)] } ?: ""

    /** Le genre d'un morceau : celui qu'on vient de lui choisir, sinon là où il est rangé, sinon celui de son artiste ; vide s'il est inconnu. */
    fun genreOf(item: Item): String {
        val first by lazy { Keys.splitArtists(item.artist).firstOrNull()?.let(Keys::norm) ?: "" }
        return (moves[item.key] ?: movedArtists[first] ?: places[item.key] ?: wishDirs[item.key] ?: homeOf(item.artist)).substringBefore('/')
    }

    /** Ses morceaux déjà sur le PC, signés par cet artiste, et rangés ailleurs que dans ce genre. */
    fun elsewhere(artist: String, genre: String): List<Item> {
        val k = Keys.norm(artist)
        return tracks.filter { t -> Keys.splitArtists(t.artist).firstOrNull()?.let(Keys::norm) == k && genreOf(t) != genre }
    }

    /** Tous les morceaux d'un genre, par titre. */
    fun inGenre(genre: String): List<Item> = byGenre[genre].orEmpty()

    private val byGenre: Map<String, List<Item>> by lazy { all.groupBy { genreOf(it) } }

    /** Toute la bibliothèque, une fois chaque morceau, par titre. */
    val all: List<Item> by lazy {
        (tracks + flames + playlists.flatMap { it.tracks }).distinctBy { it.key }.sortedWith(compareBy<Item> { Keys.norm(it.title) }.thenBy { it.key })
    }

    /** Les artistes, par nom ; un morceau à plusieurs compte pour chacun. */
    val artists: List<Shelf> by lazy {
        val names = HashMap<String, String>()
        val lists = HashMap<String, ArrayList<Item>>()
        for (t in all) for (a in Keys.splitArtists(t.artist).distinctBy(Keys::norm)) {
            val key = Keys.norm(a).ifEmpty { continue }
            // « Vinka » plutôt que « VINKA »
            names.merge(key, a) { old, new -> if (old == old.uppercase() && new != new.uppercase()) new else old }
            lists.getOrPut(key) { ArrayList() }.add(t)
        }
        lists.map { (key, l) -> Shelf(key, names.getValue(key), l) }.sortedBy { it.key }
    }

    /** Les morceaux d'un artiste. */
    fun by(artist: String): List<Item> = Keys.norm(artist).let { k -> artists.firstOrNull { it.key == k }?.tracks.orEmpty() }

    private fun note(key: String, video: String) {
        if (video.isNotEmpty()) videos.putIfAbsent(key, video)
    }

    /** À trier : téléchargés depuis moins de 30 jours, ni écoutés ni flammés (comme l'accueil du PC). */
    fun toSort(now: Long): List<Item> = tracks.filter { it.at > now - 30 * DAY && it.key !in heard && it.key !in lit }

    /** L'identifiant YouTube connu pour un morceau, sinon vide. */
    fun videoOf(key: String): String = videos[key] ?: ""

    fun isLit(item: Item): Boolean = item.key in lit

    fun isHeard(item: Item): Boolean = item.key in heard

    /** Les playlists qui contiennent ce morceau. */
    fun listsWith(key: String): Set<String> = playlists.filter { p -> p.tracks.any { it.key == key } }.map { it.id }.toSet()

    companion object {
        const val DAY = 86_400_000L
        val EMPTY = Library(emptyMap())

        private fun str(e: JsonElement?): String = (e as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
        private fun number(e: JsonElement?): Long = (e as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toDoubleOrNull()?.toLong() ?: 0
    }
}

/** Une modification refusée, avec une phrase à montrer. */
class Refused(message: String) : Exception(message)

/** Les gestes de l'utilisateur, traduits en lignes à enregistrer. Chaque fonction renvoie la ligne nouvelle, ou `null` s'il n'y a rien à changer. */
class Edits(private val me: String, private val now: () -> Long = System::currentTimeMillis) {
    /** Allume ou éteint la flamme d'un morceau. Éteinte, la ligne reste (`on` à faux), comme sur le PC. */
    fun toggleFlame(known: Map<RecKey, Rec>, item: Item): Rec {
        val old = known[RecKey(Kinds.FLAME, item.key)]
        val live = old?.takeIf { !it.gone }
        val set = buildJsonObject {
            // le PC garde le nom sous lequel la flamme a été posée la première fois
            put("artist", live?.text("artist")?.ifEmpty { null } ?: item.artist)
            put("title", live?.text("title")?.ifEmpty { null } ?: item.title)
            put("video", item.video.ifEmpty { live?.text("video") ?: "" })
            put("on", !(live?.flag("on") ?: false))
        }
        return Merge.put(old, Kinds.FLAME, item.key, set, now(), me)
    }

    /** Marque un morceau comme écouté (ou écarté). */
    fun markHeard(known: Map<RecKey, Rec>, key: String): Rec? {
        val old = known[RecKey(Kinds.HEARD, key)]
        if (old != null && !old.gone) return null
        return Merge.put(old, Kinds.HEARD, key, JsonObject(emptyMap()), now(), me)
    }

    /** Remet un morceau parmi ceux à trier. */
    fun unmarkHeard(known: Map<RecKey, Rec>, key: String): Rec? {
        val old = known[RecKey(Kinds.HEARD, key)]?.takeIf { !it.gone } ?: return null
        return Merge.remove(old, now(), me)
    }

    /** Crée une playlist dans un genre, ou à la racine de la bibliothèque si `dir` est vide. */
    fun createPlaylist(known: Map<RecKey, Rec>, name: String, dir: String = ""): Rec {
        val clean = name.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) throw Refused("Donne un nom à la playlist.")
        // sur le PC, une playlist est un dossier : son nom doit pouvoir en être un (`library::safe_name`)
        if (clean.any { it in "/\\:*?\"<>|" || Character.isISOControl(it) } || clean.startsWith(".") || clean.endsWith(".") || clean.length > 80) {
            throw Refused("Ce nom ne convient pas : évite / \\ : * ? \" < > | et les points au début ou à la fin.")
        }
        val id = Keys.playlistId(dir, clean)
        val old = known[RecKey(Kinds.PLAYLIST, id)]
        if (old != null && !old.gone) throw Refused("Une playlist porte déjà ce nom.")
        return Merge.put(old, Kinds.PLAYLIST, id, Fields.of("name" to clean, "dir" to dir, "tracks" to JsonArray(emptyList())), now(), me)
    }

    /** Ajoute un morceau à la fin d'une playlist ; `null` s'il y est déjà. */
    fun addToPlaylist(known: Map<RecKey, Rec>, id: String, item: Item): Rec? {
        val old = known[RecKey(Kinds.PLAYLIST, id)]?.takeIf { !it.gone } ?: throw Refused("Cette playlist n'existe plus.")
        val tracks = (old.d["tracks"] as? JsonArray).orEmpty()
        if (tracks.any { keyOf(it) == item.key }) return null
        val entry = Fields.of("artist" to item.artist, "title" to item.title, "duration" to item.duration, "video" to item.video)
        return Merge.put(old, Kinds.PLAYLIST, id, Fields.of("tracks" to JsonArray(tracks + entry)), now(), me)
    }

    /** Retire un morceau d'une playlist ; `null` s'il n'y est pas. */
    fun removeFromPlaylist(known: Map<RecKey, Rec>, id: String, key: String): Rec? {
        val old = known[RecKey(Kinds.PLAYLIST, id)]?.takeIf { !it.gone } ?: return null
        val tracks = (old.d["tracks"] as? JsonArray).orEmpty()
        val kept = tracks.filter { keyOf(it) != key }
        if (kept.size == tracks.size) return null
        return Merge.put(old, Kinds.PLAYLIST, id, Fields.of("tracks" to JsonArray(kept)), now(), me)
    }

    /** Choisit le genre d'un artiste ; `null` si c'est déjà le sien. */
    fun setHome(known: Map<RecKey, Rec>, artist: String, dir: String): Rec? {
        val id = Keys.norm(artist)
        val old = known[RecKey(Kinds.HOME, id)]
        if (id.isEmpty() || dir.isEmpty() || old != null && !old.gone && old.text("dir") == dir) return null
        return Merge.put(old, Kinds.HOME, id, Fields.of("name" to artist, "dir" to dir), now(), me)
    }

    /** Demande un morceau au PC. `dir` : son genre ; vide, le PC suit celui de l'artiste. `of` : l'artiste demandé en entier, dont les duos restent dans son dossier. `null` s'il est déjà demandé là. */
    fun wish(known: Map<RecKey, Rec>, item: Item, dir: String, of: String = ""): Rec? {
        if (!VIDEO.matches(item.video)) throw Refused("Ce morceau est introuvable sur YouTube Music.")
        val old = known[RecKey(Kinds.WISH, item.key)]
        if (old != null && !old.gone && old.text("dir") == dir && old.text("of") == of) return null
        return Merge.put(old, Kinds.WISH, item.key, Fields.of("artist" to item.artist, "title" to item.title, "video" to item.video, "duration" to item.duration, "dir" to dir, "of" to of), now(), me)
    }

    /** Demande au PC de ranger un morceau dans ce genre ; `null` si c'est déjà demandé. */
    fun move(known: Map<RecKey, Rec>, key: String, dir: String): Rec? = move(known, key, Fields.of("dir" to dir))

    /** Demande au PC d'y ranger tous les morceaux d'un artiste. */
    fun moveArtist(known: Map<RecKey, Rec>, artist: String, dir: String): Rec? = move(known, Keys.norm(artist), Fields.of("artist" to artist, "dir" to dir))

    private fun move(known: Map<RecKey, Rec>, id: String, d: JsonObject): Rec? {
        val old = known[RecKey(Kinds.MOVE, id)]
        if (id.isEmpty() || old != null && !old.gone && old.d["dir"] == d["dir"]) return null
        return Merge.put(old, Kinds.MOVE, id, d, now(), me)
    }

    fun unwish(known: Map<RecKey, Rec>, key: String): Rec? =
        known[RecKey(Kinds.WISH, key)]?.takeIf { !it.gone }?.let { Merge.remove(it, now(), me) }

    private val VIDEO = Regex("[A-Za-z0-9_-]{11}")

    private fun keyOf(e: JsonElement): String? {
        val o = e as? JsonObject ?: return null
        fun s(n: String) = (o[n] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
        return Keys.trackKey(s("artist"), s("title"))
    }
}

/** Durées : « 3:42 » d'un côté, secondes de l'autre. */
object Durations {
    fun show(seconds: Long): String {
        if (seconds <= 0) return ""
        val (h, m, s) = Triple(seconds / 3600, seconds / 60 % 60, seconds % 60)
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** 0 si le texte n'est pas une durée. */
    fun seconds(text: String): Long {
        val parts = text.split(":")
        if (parts.size !in 2..3 || parts.any { it.isEmpty() || !it.all(Char::isDigit) || it.length > 4 }) return 0
        return parts.fold(0L) { acc, p -> acc * 60 + p.toLong() }
    }
}
