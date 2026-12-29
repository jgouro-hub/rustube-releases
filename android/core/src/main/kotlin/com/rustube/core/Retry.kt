package com.rustube.core

/** Que faire quand un morceau ne part pas. */
sealed interface Retry {
    /** Le même, après cette attente. */
    data class Again(val ms: Long) : Retry
    /** Le suivant. */
    data object Skip : Retry
    data object Stop : Retry

    companion object {
        /** YouTube a mal répondu, ou l'adresse du son a expiré. */
        private val FLAKY = longArrayOf(500, 3_000, 8_000)
        /** Le temps de retrouver du réseau : un tunnel, un passage du Wi-Fi à la 4G. */
        private val OFFLINE = longArrayOf(1_000, 3_000, 8_000, 15_000, 30_000)
        /** Morceaux passés d'affilée sans rien jouer. */
        private const val SKIPS = 3

        /** `tries` : essais déjà refaits pour ce morceau. `skipped` : morceaux déjà passés d'affilée. */
        fun next(why: StreamFail, tries: Int, skipped: Int, more: Boolean): Retry {
            val waits = when (why) {
                StreamFail.FLAKY -> FLAKY
                StreamFail.OFFLINE -> OFFLINE
                // un titre retiré ne reviendra pas ; un appareil refusé, insister aggrave
                StreamFail.GONE, StreamFail.BLOCKED -> LongArray(0)
            }
            waits.getOrNull(tries)?.let { return Again(it) }
            val passable = why == StreamFail.GONE || why == StreamFail.FLAKY
            return if (passable && more && skipped < SKIPS) Skip else Stop
        }
    }
}
