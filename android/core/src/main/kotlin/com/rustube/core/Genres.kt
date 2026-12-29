package com.rustube.core

/** La couleur de chaque genre, la même que sur le PC (`genres::colors`) : tirée du nom, la suivante si elle est prise. */
object Genres {
    val COLORS = listOf(
        0xFFFF9F45, 0xFF4FB3F6, 0xFFA8D84E, 0xFFD376F2, 0xFFF6D04D, 0xFF3FD0C0,
        0xFFFF7AB8, 0xFF6B8CFF, 0xFF4FCB7A, 0xFFC9A27E, 0xFF9B7BFF, 0xFF9FB4C7,
    )

    /** Place de chaque genre dans `COLORS`. */
    fun places(names: List<String>): Map<String, Int> {
        val n = COLORS.size
        var used = BooleanArray(n)
        // l'ordre des octets, comme le PC
        return names.sortedWith { a, b -> bytes(a.lowercase(), b.lowercase()) }.associateWith { name ->
            if (used.all { it }) used = BooleanArray(n)
            var h = 2166136261L
            for (c in name.lowercase().encodeToByteArray()) h = (h xor (c.toLong() and 0xFF)) * 16777619L and 0xFFFFFFFFL
            val at = (0 until n).map { ((h % n).toInt() + it) % n }.first { !used[it] }
            used[at] = true
            at
        }
    }

    private fun bytes(a: String, b: String): Int {
        val (x, y) = a.encodeToByteArray() to b.encodeToByteArray()
        for (i in 0 until minOf(x.size, y.size)) {
            val d = (x[i].toInt() and 0xFF) - (y[i].toInt() and 0xFF)
            if (d != 0) return d
        }
        return x.size - y.size
    }
}
