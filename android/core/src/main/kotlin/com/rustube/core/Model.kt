package com.rustube.core

/** Un morceau de YouTube Music. `duration` : « 3:41 », vide si inconnue. */
data class Song(val id: String, val artist: String, val title: String, val duration: String = "") {
    val key: String get() = Keys.trackKey(artist, title)
}

/** Un album, un single ou un EP de YouTube Music. `about` : « 2019 », « EP, 2023 ». */
data class Release(val id: String, val title: String, val about: String, val cover: String, val album: Boolean)

/** Un artiste vu par Deezer. */
data class Neighbor(val name: String, val id: Long, val fans: Long = 0, val picture: String = "")

/** Un fichier du dossier caché de l'appli dans le Drive. */
data class CloudFile(val id: String, val name: String, /** Empreinte du contenu ; vide si inconnue. */ val print: String = "")

/**
 * Le dossier caché de l'appli. Les appels bloquent : à faire hors du fil de l'écran.
 * Une panne de réseau lève `java.io.IOException` ; un accès refusé lève [CloudDenied].
 */
interface CloudFiles {
    fun list(): List<CloudFile>
    fun read(id: String): String
    /** Crée le fichier et renvoie son identifiant. */
    fun create(name: String, body: String): String
    fun update(id: String, body: String)
}

/** L'accès à Google n'est plus valable : il faut se reconnecter. */
class CloudDenied(message: String = "Connexion à Google nécessaire.") : Exception(message)

/** Le fichier n'existe plus dans le Drive (effacé depuis un autre appareil). */
class CloudMissing(message: String = "Fichier introuvable dans le Drive.") : java.io.IOException(message)

/** Le son d'un morceau, prêt à être lu. */
data class AudioStream(
    val url: String, val mime: String, val bitrate: Int, val ext: String,
    /** Le même son dans sa version la plus légère, pour en dessiner l'onde. */
    val light: String = url,
)

/** Pourquoi un morceau ne peut pas être lu. */
enum class StreamFail {
    /** YouTube refuse cet appareil (vérification anti-robot, connexion demandée). */
    BLOCKED,
    /** Ce titre-là n'est pas lisible : retiré, privé, limité. */
    GONE,
    /** YouTube a mal répondu : le même essai peut passer. */
    FLAKY,
    /** Pas de réseau. */
    OFFLINE,
}

class StreamUnavailable(val why: StreamFail, message: String) : Exception(message)

/** Trouve le son d'une vidéo. Bloquant. Lève [StreamUnavailable]. */
fun interface StreamResolver {
    fun resolve(videoId: String): AudioStream
}
