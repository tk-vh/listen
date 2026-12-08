package com.listen.app

import android.app.Application
import com.listen.app.artwork.ArtworkRepository
import com.listen.data.DataGraph
import com.listen.playback.PlaybackGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

class ListenApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        graph.artwork.trim(level)
    }
}

/** Manual DI root, one per process. The playback service reads its share through [PlaybackGraph]. */
class AppGraph(app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val data = DataGraph(app, appScope)
    val playback = PlaybackGraph(app, data.library, data.playlists, data.resume, appScope)
    val settings = SettingsStore(app, appScope)
    val artwork = ArtworkRepository(data.artworkLoader, File(app.cacheDir, "artwork"))

    val library get() = data.library
    val playlists get() = data.playlists
    val tagEditor get() = data.tagEditor
    val player get() = playback.player
    val spectrum get() = playback.spectrum
}
