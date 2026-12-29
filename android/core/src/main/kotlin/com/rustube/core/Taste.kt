package com.rustube.core

/** L'écoute rapide : trente secondes de chaque morceau, autour de son drop. Les mêmes règles que sur le PC. */
object Taste {
    const val LENGTH = 30_000L
    /** De quoi sentir venir le drop. */
    private const val LEAD = 8_000L

    /** Où commence l'extrait : juste avant le premier drop, sinon au tiers ; un morceau court (ou de durée inconnue) commence au début. */
    fun start(total: Long, drop: Float?): Long {
        if (total < LENGTH * 3 / 2) return 0
        val at = if (drop != null) (total * drop.coerceIn(0f, 1f)).toLong() - LEAD else total / 3
        return at.coerceIn(0, total - LENGTH)
    }

    /** Volume à cet endroit de l'extrait : il entre et sort en fondu. `more` : un autre suit. */
    fun volume(pos: Long, from: Long, until: Long, more: Boolean): Float {
        val up = (pos - from).coerceAtLeast(0) / 350f + 0.1f
        val down = if (more) (until - pos).coerceAtLeast(0) / 700f else 1f
        return minOf(up, down).coerceIn(0f, 1f)
    }
}

/** Ce qu'on a écouté en dernier sur ce téléphone, du plus récent au plus ancien, une fois chacun. */
object Recents {
    const val MOST = 40

    fun <T> push(list: List<T>, x: T, key: (T) -> String): List<T> = (listOf(x) + list.filter { key(it) != key(x) }).take(MOST)

    /** Une ligne par morceau : artiste, titre, vidéo, durée, séparés par des tabulations. */
    fun write(list: List<Item>): String = list.joinToString("\n") { i -> listOf(i.artist, i.title, i.video, i.duration).joinToString("\t") { it.replace(Regex("[\t\n\r]"), " ") } }

    fun read(text: String): List<Item> = text.lineSequence().map { it.split('\t') }.filter { it.size == 4 && it[1].isNotEmpty() }.map { Item(it[0], it[1], it[2], it[3]) }.toList()

    /** Les playlists qui ont servi en dernier d'abord : lues ici, ou changées n'importe où. */
    fun lists(all: List<Playlist>, played: Map<String, Long>): List<Playlist> = all.filter { it.tracks.isNotEmpty() }.sortedByDescending { maxOf(it.at, played[it.id] ?: 0) }
}
