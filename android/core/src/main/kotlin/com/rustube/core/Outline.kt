package com.rustube.core

/** Une partie d'un morceau (intro, break, drop...), de `from` à `to`, en part du morceau (0 à 1). */
data class Part(val kind: Kind, val from: Float, val to: Float) {
    /** Les lettres du format partagé avec le PC. */
    enum class Kind(val letter: Char, val label: String) {
        INTRO('I', "Intro"), GROOVE('G', "Groove"), BREAK('B', "Break"), BREAKDOWN('N', "Breakdown"), VERSE('V', "Couplet"),
        CHORUS('C', "Refrain"), BUILD('U', "Montée"), DROP('D', "Drop"), OUTRO('O', "Outro"),
    }
}

/**
 * Le dessin d'un morceau : 200 colonnes de trois hauteurs (tout, basses, basses et médiums), et ses parties.
 * Le même texte que sur le PC : une onde (un caractère par hauteur), puis « 174.0|I0 D250 O900 ».
 */
class Outline(val wave: ByteArray, val parts: List<Part> = emptyList(), val bpm: Float = 0f) {
    val columns: Int get() = wave.size / 3

    /** Hauteur de 0 à 1 ; `k` : 0 tout, 1 basses, 2 basses et médiums. */
    fun level(column: Int, k: Int): Float = (wave[column * 3 + k].toInt() and 0xff) / 63f

    /** Le prochain drop (ou refrain) après `x`, sinon le premier ; `null` s'il n'y en a pas. */
    fun nextDrop(x: Float): Part? {
        val drops = parts.filter { it.kind == Part.Kind.DROP || it.kind == Part.Kind.CHORUS }
        return drops.firstOrNull { it.from > x + 0.002f } ?: drops.firstOrNull()
    }

    companion object {
        const val COLUMNS = 200
        private const val LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

        /** `null` si l'onde est vide ou abîmée. */
        fun read(wave: String, parts: String = ""): Outline? {
            if (wave.length != COLUMNS * 3) return null
            val b = ByteArray(wave.length)
            for (i in wave.indices) b[i] = LETTERS.indexOf(wave[i]).also { if (it < 0) return null }.toByte()
            return Outline(b, parts(parts), parts.substringBefore('|', "").toFloatOrNull() ?: 0f)
        }

        private fun parts(text: String): List<Part> {
            val at = text.substringAfter('|', "").split(' ').mapNotNull { s ->
                val kind = Part.Kind.entries.firstOrNull { it.letter == s.firstOrNull() } ?: return@mapNotNull null
                kind to ((s.drop(1).toIntOrNull()?.takeIf { it in 0..1000 } ?: return@mapNotNull null) / 1000f)
            }
            return at.mapIndexed { i, (kind, from) -> Part(kind, from, at.getOrNull(i + 1)?.second ?: 1f) }.filter { it.to > it.from }
        }

        /** Le fichier d'un PC, une ligne par morceau : clé, onde, parties, séparées par des tabulations. Rien n'est décodé ici. */
        fun lines(text: String): Map<String, Pair<String, String>> {
            val out = HashMap<String, Pair<String, String>>()
            for (l in text.lineSequence()) {
                val c = l.split('\t')
                if (c.size >= 3 && c[1].length == COLUMNS * 3) out[c[0]] = c[1] to c[2]
            }
            return out
        }
    }
}

/** Le fichier des ondes d'un appareil : `ondes-<appareil>.txt`. */
object WaveFile {
    private val NAME = Regex("ondes-([0-9a-f]{16})\\.txt")
    fun ours(name: String): Boolean = NAME.matches(name)
}
