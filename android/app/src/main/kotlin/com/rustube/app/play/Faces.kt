package com.rustube.app.play

import android.content.Context
import com.rustube.core.Keys
import com.rustube.net.Deezer
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Les photos des artistes : leur adresse, gardée d'un lancement à l'autre. L'image elle-même est gardée par Coil. */
class Faces(context: Context, private val deezer: Deezer) {
    private val prefs = context.getSharedPreferences("visages", Context.MODE_PRIVATE)
    private val out = MutableStateFlow(prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap())
    private val one = Mutex()
    /** Cherchés sans succès depuis le lancement. */
    private val none = HashSet<String>()

    /** Nom normalisé de l'artiste -> adresse de sa photo. */
    val known: StateFlow<Map<String, String>> = out

    /** Cherche la photo d'un artiste. Un à la fois : Deezer limite le débit. */
    suspend fun look(name: String) {
        val key = Keys.norm(name)
        if (key.isEmpty()) return
        one.withLock {
            if (key in out.value || key in none) return
            try {
                val url = withContext(Dispatchers.IO) { deezer.find(name)?.picture } ?: ""
                if (url.isEmpty()) none.add(key) else keep(key, url)
            } catch (_: IOException) {
                // pas de réseau : on redemandera
            }
        }
    }

    private fun keep(key: String, url: String) {
        out.update { it + (key to url) }
        prefs.edit().putString(key, url).apply()
    }
}
