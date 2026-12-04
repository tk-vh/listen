package com.listen.playback

import android.content.Context
import android.util.Log
import com.listen.domain.Library
import com.listen.domain.PlaybackSnapshot
import com.listen.domain.Playlists
import com.listen.domain.ResumeStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PlaybackGraph(
    context: Context,
    library: Library,
    playlists: Playlists,
    resumeStore: ResumeStore,
    appScope: CoroutineScope,
) {
    private val ring = SpectrumRing()
    init {
        ServiceDependencies.instance = ServiceDependencies(library, playlists, resumeStore, ring, appScope)
    }
    val spectrum: SpectrumSource = ring
    val player: Player = PlayerImpl(context.applicationContext, library, appScope)
}

internal class ServiceDependencies(
    val library: Library,
    val playlists: Playlists,
    val resumeStore: ResumeStore,
    val ring: SpectrumRing,
    private val appScope: CoroutineScope,
) {
    private var pendingSave: PlaybackSnapshot? = null
    private var writer: Job? = null

    suspend fun load(): PlaybackSnapshot? {
        writer?.join()
        return withContext(Dispatchers.IO) {
            try {
                resumeStore.load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("ListenPlayback", "Could not load playback position", e)
                null
            }
        }
    }

    fun save(snapshot: PlaybackSnapshot) {
        pendingSave = snapshot
        if (writer?.isActive == true) return
        writer = appScope.launch(Dispatchers.Main.immediate) {
            while (true) {
                val latest = pendingSave ?: break
                pendingSave = null
                try {
                    withContext(Dispatchers.IO) { resumeStore.save(latest) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("ListenPlayback", "Could not save playback position", e)
                }
            }
        }
    }

    companion object {
        @Volatile lateinit var instance: ServiceDependencies
    }
}
