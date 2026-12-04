package com.listen.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.Player as MediaPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.listen.domain.Library
import com.listen.domain.PlayMode
import com.listen.domain.Progress
import com.listen.domain.QueueEntryId
import com.listen.domain.SleepRequest
import com.listen.domain.SleepView
import com.listen.domain.TrackId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Duration

internal class PlayerImpl(
    private val context: Context,
    private val library: Library,
    private val scope: CoroutineScope,
) : Player {
    private val updates = MutableStateFlow(PlaybackState.Idle)
    override val state = updates.asStateFlow()
    private val pending = ArrayDeque<ListenCommand>()
    private var connection: Job? = null
    private var controller: MediaController? = null
    private var rows: List<QueueRow> = emptyList()
    private var indices: Map<QueueEntryId, Int> = emptyMap()
    private var mode = PlayMode.RepeatAll
    private var sleep: SleepView = SleepView.Off

    private val events = object : MediaPlayer.Listener {
        override fun onEvents(player: MediaPlayer, events: MediaPlayer.Events) {
            if (events.containsAny(MediaPlayer.EVENT_TIMELINE_CHANGED, MediaPlayer.EVENT_POSITION_DISCONTINUITY,
                    MediaPlayer.EVENT_MEDIA_ITEM_TRANSITION, MediaPlayer.EVENT_PLAYBACK_STATE_CHANGED,
                    MediaPlayer.EVENT_IS_PLAYING_CHANGED, MediaPlayer.EVENT_PLAYBACK_PARAMETERS_CHANGED)) {
                refresh(events.contains(MediaPlayer.EVENT_TIMELINE_CHANGED))
            }
        }
    }

    private val listener = object : MediaController.Listener {
        override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
            if (controller === this@PlayerImpl.controller) {
                readExtras(extras)
                refresh(false)
            }
        }

        override fun onDisconnected(controller: MediaController) {
            if (controller !== this@PlayerImpl.controller) return
            this@PlayerImpl.controller = null
            updates.value = PlaybackState.Idle
            connect()
        }
    }

    init {
        scope.launch(Dispatchers.Main.immediate) {
            try {
                updates.subscriptionCount.collect { if (it > 0) connect() }
            } finally {
                controller?.release()
                controller = null
            }
        }
        scope.launch(Dispatchers.Main.immediate) { library.snapshot.collect { refresh(true) } }
    }

    private fun connect() {
        if (controller != null || connection?.isActive == true) return
        connection = scope.launch(Dispatchers.Main.immediate) {
            var backoff = 250L
            while (isActive && (pending.isNotEmpty() || updates.subscriptionCount.value > 0)) {
                val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
                val connected = try {
                    MediaController.Builder(context, token).setApplicationLooper(Looper.getMainLooper())
                        .setListener(listener).buildAsync().await()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("ListenPlayback", "Could not connect to playback service", e)
                    delay(backoff)
                    backoff = minOf(backoff * 2, 5_000L)
                    continue
                }
                controller = connected
                connected.addListener(events)
                readExtras(connected.sessionExtras)
                refresh(true)
                while (pending.isNotEmpty()) send(connected, pending.removeFirst())
                break
            }
        }
    }

    private fun readExtras(extras: Bundle) {
        val decoded = SessionExtras.decode(extras)
        mode = decoded.first
        sleep = decoded.second
    }

    private fun refresh(rebuildQueue: Boolean) {
        val c = controller ?: return
        if (rebuildQueue) {
            val snapshot = library.snapshot.value
            val updated = buildList {
                for (i in 0 until c.mediaItemCount) {
                    val entry = MediaIdCodec.decode(c.getMediaItemAt(i).mediaId) ?: continue
                    val track = snapshot[entry.track] ?: continue
                    add(QueueRow(entry.id, track))
                }
            }
            if (rows != updated) {
                rows = updated
                indices = rows.indices.associateBy { rows[it].entry }
            }
        }
        val index = c.currentMediaItem?.let { MediaIdCodec.decode(it.mediaId)?.id }?.let(indices::get) ?: -1
        val current = rows.getOrNull(index)
        val progress = if (current == null) Progress.Zero else Progress(
            c.currentPosition, SystemClock.elapsedRealtime(), c.duration.takeIf { it > 0 } ?: current.track.durationMs,
            if (c.isPlaying) c.playbackParameters.speed else 0f,
        )
        updates.value = PlaybackState(current, rows, index, c.isPlaying, progress, mode, sleep)
    }

    private fun dispatch(command: ListenCommand) {
        scope.launch(Dispatchers.Main.immediate) {
            val c = controller
            if (c != null) send(c, command) else {
                pending.addLast(command)
                connect()
            }
        }
    }

    private fun send(c: MediaController, command: ListenCommand) {
        c.sendCustomCommand(command.action.sessionCommand, command.arguments())
    }

    override fun play(tracks: List<TrackId>, startAt: Int, mode: PlayMode?) = dispatch(ListenCommand.Play(tracks.toList(), startAt, mode))
    override fun playNext(tracks: List<TrackId>) = dispatch(ListenCommand.PlayNext(tracks.toList()))
    override fun enqueue(tracks: List<TrackId>) = dispatch(ListenCommand.Enqueue(tracks.toList()))
    override fun toggle() = dispatch(ListenCommand.Toggle)
    override fun next() = dispatch(ListenCommand.Next)
    override fun previous() = dispatch(ListenCommand.Previous)
    override fun seekTo(positionMs: Long) = dispatch(ListenCommand.Seek(positionMs))
    override fun skipTo(entry: QueueEntryId) = dispatch(ListenCommand.Skip(entry))
    override fun setMode(mode: PlayMode) = dispatch(ListenCommand.Mode(mode))
    override fun moveInQueue(entry: QueueEntryId, toIndex: Int) = dispatch(ListenCommand.Move(entry, toIndex))
    override fun removeFromQueue(entry: QueueEntryId) = dispatch(ListenCommand.Remove(entry))
    override fun sleep(request: SleepRequest?) = dispatch(ListenCommand.Sleep(request))
    override fun extendSleep(by: Duration) = dispatch(ListenCommand.Extend(by))
    override fun reload() = dispatch(ListenCommand.Reload)
}
