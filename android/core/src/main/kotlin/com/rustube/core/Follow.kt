package com.rustube.core

/** La file ne s'arrête pas : arrivée à son dernier morceau, elle se prolonge avec ce qui lui ressemble. */
object Follow {
    /** Morceaux ajoutés d'un coup (comme sur le PC). */
    const val LOT = 25

    /**
     * La suite d'une file.
     * @param queue ce que la file contient déjà
     * @param radio la radio YouTube Music du dernier morceau (peut être vide : pas de réseau, titre sans radio)
     * @param own les morceaux de l'utilisateur (bangers, téléchargés), pour quand la radio ne donne rien
     */
    fun next(queue: List<Item>, radio: List<Item>, own: List<Item>, seed: Long): List<Item> {
        val skip = queue.mapTo(HashSet()) { it.key }
        val found = radio.filter { it.video.isNotEmpty() && skip.add(it.key) }.take(LOT)
        if (found.isNotEmpty()) return found
        val mixed = own.distinctBy { it.key }.shuffled(java.util.Random(seed))
        val fresh = mixed.filter { it.key !in skip }.take(LOT)
        if (fresh.isNotEmpty()) return fresh
        // tout a déjà été joué : on recommence par le plus ancien
        val late = queue.drop(queue.size / 2).mapTo(HashSet()) { it.key }
        return mixed.filter { it.key !in late }.take(LOT)
    }

    /** Un morceau compte comme « écouté » après 20 secondes, ou la moitié s'il est plus court (comme sur le PC). */
    fun heard(positionMs: Long, durationMs: Long): Boolean = positionMs >= 20_000 || durationMs > 0 && positionMs * 2 >= durationMs
}

/** Retrouver sur YouTube Music un morceau dont on ne connaît que l'artiste et le titre. */
object Match {
    fun query(artist: String, title: String): String = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")

    /** Le résultat qui porte la même clé ; sinon le même titre ; sinon le premier. */
    fun best(artist: String, title: String, hits: List<Song>): Song? {
        val key = Keys.trackKey(artist, title)
        val clean = Keys.cleanTitle(title)
        return hits.firstOrNull { it.key == key } ?: hits.firstOrNull { Keys.cleanTitle(it.title) == clean } ?: hits.firstOrNull()
    }
}
