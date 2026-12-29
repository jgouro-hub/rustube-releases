package com.rustube.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.rustube.app.data.Db
import com.rustube.app.data.Repo
import com.rustube.app.play.Faces
import com.rustube.app.play.Locator
import com.rustube.app.play.Waves
import com.rustube.app.sync.Auth
import com.rustube.app.sync.Syncer
import com.rustube.app.update.Updater
import com.rustube.net.Deezer
import com.rustube.net.NewPipeResolver
import com.rustube.net.YtMusic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Tout ce que l'appli partage entre ses écrans, son lecteur et sa synchronisation. Créé une fois, au lancement. */
class Graph(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val prefs = context.getSharedPreferences("rustube", Context.MODE_PRIVATE)
    private val db = Room.databaseBuilder(context, Db::class.java, "rustube.db").build()

    val repo = Repo(db, prefs, scope)
    val music = YtMusic(http)
    val deezer = Deezer(http)
    val faces = Faces(context, deezer)
    val auth = Auth(context, prefs)
    val updater = Updater(context, http, scope)
    val locator = Locator(repo, music, NewPipeResolver(http))
    val waves = Waves(context, locator, http, scope)
    val syncer = Syncer(context, repo, auth, waves, http, prefs, scope)

    init {
        repo.onChange = { syncer.pushSoon() }
        scope.launch {
            launch { waves.load() }
            repo.load()
            syncer.start()
        }
    }
}

class RustubeApp : Application() {
    lateinit var graph: Graph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = Graph(this)
    }
}

val Context.graph: Graph get() = (applicationContext as RustubeApp).graph
