package com.rustube.core

/**
 * Les clés qui désignent un artiste ou un morceau, identiques à celles de Rustube sur PC
 * (`discover::norm`, `split_artists`, `clean_title`, `track_key`). Tout se fait par caractère Unicode
 * entier, sans normalisation : « ß » et « œ » restent tels quels.
 */
object Keys {
    /** Mots qui ne changent pas le morceau : « (Official Video) », « [HD] », « (feat. X) »... */
    private val NOISE = setOf("feat", "ft", "featuring", "remaster", "remastered", "official", "video", "audio", "lyrics", "lyric", "visualizer", "hd", "hq", "4k")

    /** Lettre ou chiffre au sens d'Unicode (`char::is_alphanumeric` de Rust). */
    private fun alnum(cp: Int): Boolean = Character.isAlphabetic(cp) || when (Character.getType(cp).toByte()) {
        Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true
        else -> false
    }

    /** Minuscules, sans ponctuation : sert à comparer des noms. */
    fun norm(s: String): String {
        val low = s.lowercase()
        val out = StringBuilder(low.length)
        var i = 0
        while (i < low.length) {
            val cp = low.codePointAt(i)
            if (alnum(cp)) out.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        return out.toString()
    }

    /** « A, B feat. C » -> [A, B, C] */
    fun splitArtists(s: String): List<String> =
        s.replace(" feat. ", ", ").replace(" ft. ", ", ").replace(" x ", ", ").split(", ")
            .map { trim(it) }
            .filter { it.isNotEmpty() && it != "NA" && !asciiEqualsIgnoreCase(it, "various artists") }

    /** Titre ramené à l'essentiel. Les remix, VIP, extended... sont conservés : ce sont d'autres morceaux. */
    fun cleanTitle(t: String): String {
        val cps = t.codePoints().toArray()
        val out = StringBuilder()
        var i = 0
        while (i < cps.size) {
            val c = cps[i]
            if (c == '('.code || c == '['.code) {
                val close = if (c == '('.code) ')'.code else ']'.code
                var j = -1
                for (x in i + 1 until cps.size) if (cps[x] == close) { j = x - (i + 1); break }
                if (j >= 0) {
                    val inner = String(cps, i + 1, j).lowercase()
                    if (words(inner).any { it in NOISE }) {
                        i += j + 2
                        continue
                    }
                }
            }
            out.appendCodePoint(c)
            i++
        }
        val low = out.toString().lowercase()
        val cut = listOf(" feat.", " feat ", " ft.", " ft ", " featuring ").map { low.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: low.length
        return norm(low.substring(0, cut))
    }

    /** Clé de comparaison : premier artiste + titre nettoyé. */
    fun trackKey(artist: String, title: String): String = norm(splitArtists(artist).firstOrNull() ?: "") + "|" + cleanTitle(title)

    /** Clé d'une playlist : `dossier/nom` en minuscules ; à la racine, le nom seul. */
    fun playlistId(dir: String, name: String): String = (if (dir.isEmpty()) name else "$dir/$name").lowercase()

    /** Découpe aux caractères qui ne sont ni lettre ni chiffre. */
    private fun words(s: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            if (alnum(cp)) cur.appendCodePoint(cp) else { out.add(cur.toString()); cur.setLength(0) }
            i += Character.charCount(cp)
        }
        out.add(cur.toString())
        return out
    }

    /** Espaces Unicode retirés aux deux bouts (`str::trim` de Rust). */
    private fun trim(s: String): String {
        var a = 0
        var b = s.length
        while (a < b) { val cp = s.codePointAt(a); if (!space(cp)) break; a += Character.charCount(cp) }
        while (b > a) { val cp = s.codePointBefore(b); if (!space(cp)) break; b -= Character.charCount(cp) }
        return s.substring(a, b)
    }

    /** La propriété Unicode White_Space. */
    private fun space(cp: Int): Boolean = cp in 0x09..0x0D || cp == 0x20 || cp == 0x85 || cp == 0xA0 || cp == 0x1680 || cp in 0x2000..0x200A || cp == 0x2028 || cp == 0x2029 || cp == 0x202F || cp == 0x205F || cp == 0x3000

    private fun asciiEqualsIgnoreCase(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        for (i in a.indices) {
            val x = a[i]; val y = b[i]
            if (x != y && !(x.code < 128 && y.code < 128 && x.lowercaseChar() == y.lowercaseChar())) return false
        }
        return true
    }
}
