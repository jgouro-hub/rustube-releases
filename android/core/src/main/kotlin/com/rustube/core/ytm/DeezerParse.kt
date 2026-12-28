package com.rustube.core.ytm

import com.rustube.core.Neighbor

/** Lecture des réponses de Deezer. */
object DeezerParse {
    /** Les artistes d'une réponse ; liste vide si elle est illisible. */
    fun artists(json: String): List<Neighbor> = parseOrNull(json)["data"].items().mapNotNull { a ->
        Neighbor(
            name = a["name"].str() ?: return@mapNotNull null,
            id = a["id"].num() ?: return@mapNotNull null,
            fans = a["nb_fan"].num() ?: 0,
            picture = (a["picture_xl"].str() ?: a["picture_medium"].str()).orEmpty(),
        )
    }
}
