package com.rustube.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KeysTest {
    /** Chaque ligne de `docs/cles.tsv` du PC : artiste, titre, norm(artiste), track_key. */
    @Test
    fun `matches every reference line`() {
        val text = javaClass.getResourceAsStream("/cles.tsv")!!.readBytes().toString(Charsets.UTF_8)
        val lines = text.split("\n").filter { it.isNotEmpty() }
        assertEquals(21, lines.size)
        for (line in lines) {
            val p = line.split("\t")
            assertEquals(4, p.size, line)
            assertEquals(p[2], Keys.norm(p[0]), "norm de « ${p[0]} »")
            assertEquals(p[3], Keys.trackKey(p[0], p[1]), "clé de « ${p[0]} » / « ${p[1]} »")
        }
    }

    @Test
    fun `splits artists like the desktop`() {
        assertEquals(listOf("A", "B", "C"), Keys.splitArtists("A, B feat. C"))
        assertEquals(listOf("Skrillex", "Fred again.."), Keys.splitArtists("Skrillex x Fred again.."))
        assertEquals(emptyList<String>(), Keys.splitArtists("NA"))
        assertEquals(emptyList<String>(), Keys.splitArtists("Various Artists"))
        assertEquals(listOf("Chase & Status", "Bou"), Keys.splitArtists("Chase & Status ft. Bou"))
    }

    @Test
    fun `keeps what Rust keeps`() {
        // chiffres hors 0-9, exposants, chiffres romains : is_alphanumeric les garde
        assertEquals("x²ⅷ٣", Keys.norm("X² Ⅷ ٣"))
        // un émoji n'est ni lettre ni chiffre ; un caractère hors du plan de base reste entier
        assertEquals("a𝐁", Keys.norm("A🔥𝐁"))
        // pas de normalisation : la lettre décomposée garde sa base, l'accent seul tombe
        assertEquals("e", Keys.norm("e\u0301"))
        assertEquals("straße", Keys.norm("Straße"))
        // İ devient i + point combinant en minuscules ; le point (Mn, non alphabétique) tombe
        assertEquals("i", Keys.norm("İ"))
        assertEquals("σς", Keys.norm("ΣΣ"))
    }

    @Test
    fun `cleans titles`() {
        assertEquals("isthislove", Keys.cleanTitle("Is This Love (Official Video)"))
        assertEquals("pathetikremix", Keys.cleanTitle("Pathetik (Remix)"))
        assertEquals("titre", Keys.cleanTitle("Titre feat. Machin"))
        assertEquals("titre", Keys.cleanTitle("Titre FT. Machin (Remix)"))
        // parenthèse jamais fermée : gardée
        assertEquals("titreofficial", Keys.cleanTitle("Titre (Official"))
        assertEquals("ab", Keys.cleanTitle("A [HD] B"))
        assertTrue(Keys.trackKey("", "") == "|")
    }

    @Test
    fun `names playlists`() {
        assertEquals("tribe/a", Keys.playlistId("Tribe", "A"))
        assertEquals("soirée", Keys.playlistId("", "Soirée"))
    }
}
