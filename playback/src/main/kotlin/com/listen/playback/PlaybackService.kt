package com.listen.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Process
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.Player as MediaPlayer
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.ListenableFuture
import com.listen.domain.Arrangement
import com.listen.domain.EntryIds
import com.listen.domain.LibrarySnapshot
import com.listen.domain.PlayMode
import com.listen.domain.PlaybackSnapshot
import com.listen.domain.QueueEntryId
import com.listen.domain.QueuePlan
import com.listen.domain.QueuePlanner
import com.listen.domain.SleepView
import com.listen.domain.persisted
import com.listen.domain.view
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val dependencies get() = ServiceDependencies.instance
    private val library get() = dependencies.library
    private val commands = Mutex()
    private lateinit var initialized: Deferred<Unit>
    private lateinit var exo: ExoPlayer
    private lateinit var forwarding: ListenPlayer
    private lateinit var session: MediaSession
    private lateinit var sleep: SleepTimerDriver
    private var arrangement: Arrangement = Arrangement.InOrder(false)
    private var ready = false
    private var audibleEntry = QueueEntryId.None
    private var endedAtUs = 0L
    private var publishedExtras: Pair<PlayMode, SleepView>? = null
    private var publishedButtons: Pair<PlayMode, Boolean?>? = null
    private var reconciled: LibrarySnapshot? = null
    private var savedTimeline: Timeline? = null
    private var savedArrangement: Arrangement? = null
    private var lastSave: PlaybackSnapshot? = null

    override fun onCreate() {
        super.onCreate()
        val attributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        exo = ExoPlayer.Builder(this, ListenRenderers(this, dependencies.ring))
            .setAudioAttributes(attributes, true).setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL).build()
        exo.repeatMode = MediaPlayer.REPEAT_MODE_ALL
        forwarding = ListenPlayer(exo) { mode -> scope.launch { initialized.await(); setMode(mode) } }
        sleep = SleepTimerDriver(this, exo, scope) { updateSession(); checkpoint() }
        val builder = MediaSession.Builder(this, forwarding).setCallback(Callbacks())
        packageManager.getLaunchIntentForPackage(packageName)?.let { intent ->
            builder.setSessionActivity(PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        session = builder.build()
        exo.addListener(events)
        updateSession()
        initialized = scope.async {
            val saved = dependencies.load()
            if (saved != null) {
                sleep.restore(saved.sleep)
                // Empty is the cold StateFlow seed, not proof that all saved files disappeared.
                if (saved.entries.isNotEmpty()) library.snapshot.first { it !== LibrarySnapshot.Empty }
                val snapshot = library.snapshot.value
                applyPlan(QueuePlanner.resume(saved, { snapshot[it] != null }, ids), snapshot)
            }
            ready = true
        }
        scope.launch {
            library.snapshot.collect { if (ready) prune(library.snapshot.value) }
        }
        scope.launch { dependencies.playlists.favorites.collect { updateSession() } }
        scope.launch {
            while (true) {
                delay(10_000)
                if (exo.isPlaying) checkpoint()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    private inner class Callbacks : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val own = controller.uid == Process.myUid()
            if (!own && !controller.isTrusted) return MediaSession.ConnectionResult.reject()
            val allowed = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
            for (action in Action.entries) {
                if (own || action == Action.CycleMode || action == Action.Favorite) allowed.add(action.sessionCommand)
            }
            val transport = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                .remove(MediaPlayer.COMMAND_CHANGE_MEDIA_ITEMS).remove(MediaPlayer.COMMAND_SET_MEDIA_ITEM)
                .remove(MediaPlayer.COMMAND_SET_TRACK_SELECTION_PARAMETERS).build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailablePlayerCommands(transport).setAvailableSessionCommands(allowed.build()).build()
        }

        override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand,
                                     args: Bundle): ListenableFuture<SessionResult> = scope.future {
            val command = ListenCommand.parse(customCommand, args) ?: return@future SessionResult(SessionError.ERROR_BAD_VALUE)
            commands.withLock { initialized.await(); handle(command) }
            SessionResult(SessionResult.RESULT_SUCCESS)
        }

        override fun onPlaybackResumption(session: MediaSession, controller: MediaSession.ControllerInfo,
                                          isForPlayback: Boolean): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            initialized.await()
            prune(library.snapshot.value)
            val items = if (isForPlayback) List(exo.mediaItemCount, exo::getMediaItemAt) else listOfNotNull(exo.currentMediaItem)
            MediaSession.MediaItemsWithStartPosition(items, if (isForPlayback) exo.currentMediaItemIndex else 0, exo.currentPosition)
        }
    }

    private suspend fun handle(c: ListenCommand) {
        val snapshot = library.snapshot.value
        prune(snapshot)
        when (c) {
            is ListenCommand.Play -> {
                val selected = c.startAt.coerceIn(0, c.tracks.lastIndex.coerceAtLeast(0))
                val start = c.tracks.take(selected).count { snapshot[it] != null }
                val tracks = c.tracks.filter { snapshot[it] != null }
                applyPlan(QueuePlanner.play(tracks, start, c.mode ?: arrangement.mode, ids, Random.Default), snapshot)
                if (tracks.isNotEmpty()) {
                    exo.prepare()
                    exo.play()
                }
            }
            is ListenCommand.PlayNext -> applyPlan(QueuePlanner.playNext(exo.queueView(), arrangement, c.tracks.filter { snapshot[it] != null }, ids), snapshot)
            is ListenCommand.Enqueue -> applyPlan(QueuePlanner.enqueue(exo.queueView(), arrangement, c.tracks.filter { snapshot[it] != null }, ids), snapshot)
            is ListenCommand.Move -> applyPlan(QueuePlanner.move(exo.queueView(), arrangement, c.entry, c.to), snapshot)
            is ListenCommand.Remove -> applyPlan(QueuePlanner.remove(exo.queueView(), arrangement, setOf(c.entry)), snapshot)
            is ListenCommand.Mode -> setMode(c.mode)
            ListenCommand.CycleMode -> setMode(arrangement.mode.next())
            ListenCommand.Favorite -> exo.currentMediaItem?.queueEntry()?.track?.let {
                dependencies.playlists.setFavorite(listOf(it), it !in dependencies.playlists.favorites.value)
            }
            ListenCommand.Toggle -> Util.handlePlayPauseButtonAction(exo)
            ListenCommand.Next -> exo.seekToNextMediaItem()
            ListenCommand.Previous -> exo.seekToPrevious()
            is ListenCommand.Seek -> exo.seekTo(c.positionMs.coerceAtLeast(0))
            is ListenCommand.Skip -> {
                val index = exo.queueView().entries.indexOfFirst { it.id == c.entry }
                if (index >= 0) exo.seekToDefaultPosition(index)
            }
            is ListenCommand.Sleep -> sleep.set(c.request)
            is ListenCommand.Extend -> sleep.extend(c.by)
            // stop() keeps the playlist, position and playWhenReady; prepare() opens the files again.
            // An idle player without an error has opened nothing yet, and preparing it would post the notification.
            ListenCommand.Reload -> if (exo.mediaItemCount > 0 && (exo.playbackState != MediaPlayer.STATE_IDLE || exo.playerError != null)) {
                exo.stop()
                exo.prepare()
            }
        }
    }

    private fun setMode(mode: PlayMode) {
        val snapshot = library.snapshot.value
        prune(snapshot)
        applyPlan(QueuePlanner.setMode(exo.queueView(), arrangement, mode, Random.Default), snapshot)
    }

    private fun prune(snapshot: LibrarySnapshot) {
        if (snapshot === reconciled) return
        val previous = reconciled
        reconciled = snapshot
        val q = exo.queueView()
        val gone = q.entries.mapNotNullTo(HashSet()) { if (snapshot[it.track] == null) it.track else null }
        if (gone.isNotEmpty()) applyPlan(QueuePlanner.dropTracks(q, arrangement, gone), snapshot)
        if (previous != null) {
            for (index in 0 until exo.mediaItemCount) {
                val entry = exo.getMediaItemAt(index).queueEntry()
                val track = snapshot[entry.track] ?: continue
                if (previous[entry.track] != track) exo.replaceMediaItem(index, mediaItem(entry, track))
            }
        }
    }

    private fun applyPlan(plan: QueuePlan, snapshot: LibrarySnapshot) {
        if (plan.edits.isEmpty() && arrangement == plan.arrangement) return
        arrangement = plan.arrangement
        QueueApplier.apply(MediaTimeline(exo, snapshot), plan.edits)
        if (exo.mediaItemCount == 0 && exo.playWhenReady) exo.pause()
        exo.repeatMode = if (arrangement.mode == PlayMode.RepeatOne) MediaPlayer.REPEAT_MODE_ONE else MediaPlayer.REPEAT_MODE_ALL
        forwarding.modeChanged(arrangement.mode)
        updateSession()
        checkpoint()
    }

    private val events = object : MediaPlayer.Listener {
        override fun onPositionDiscontinuity(oldPosition: MediaPlayer.PositionInfo, newPosition: MediaPlayer.PositionInfo, reason: Int) {
            if (reason == MediaPlayer.DISCONTINUITY_REASON_AUTO_TRANSITION) endedAtUs = oldPosition.contentPositionMs * 1000
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val from = audibleEntry
            val to = mediaItem?.queueEntry()?.id ?: QueueEntryId.None
            audibleEntry = to
            when (reason) {
                MediaPlayer.MEDIA_ITEM_TRANSITION_REASON_AUTO, MediaPlayer.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> {
                    dependencies.ring.onAutoTransition(from, endedAtUs, to)
                    sleep.ended(from)
                    if (reason == MediaPlayer.MEDIA_ITEM_TRANSITION_REASON_AUTO && arrangement is Arrangement.Shuffled && exo.currentMediaItemIndex == 0) {
                        val snapshot = library.snapshot.value
                        prune(snapshot)
                        if (exo.currentMediaItem?.queueEntry()?.id == to) applyPlan(QueuePlanner.onWrapped(exo.queueView(), arrangement, Random.Default), snapshot)
                    }
                }
                else -> if (to != QueueEntryId.None) sleep.skipped(to) else if (sleep.timer.view == SleepView.EndOfTrack) sleep.set(null)
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == MediaPlayer.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) sleep.ended(audibleEntry)
        }

        override fun onEvents(player: MediaPlayer, events: MediaPlayer.Events) {
            if (events.containsAny(MediaPlayer.EVENT_MEDIA_ITEM_TRANSITION, MediaPlayer.EVENT_POSITION_DISCONTINUITY,
                    MediaPlayer.EVENT_TIMELINE_CHANGED, MediaPlayer.EVENT_PLAY_WHEN_READY_CHANGED, MediaPlayer.EVENT_IS_PLAYING_CHANGED)) {
                updateSession()
                checkpoint()
            }
        }
    }

    private fun updateSession() {
        val extras = arrangement.mode to sleep.timer.view
        if (extras != publishedExtras) {
            session.setSessionExtras(SessionExtras.encode(extras.first, extras.second))
            publishedExtras = extras
        }
        val favorite = exo.currentMediaItem?.queueEntry()?.track?.let { it in dependencies.playlists.favorites.value }
        val buttons = arrangement.mode to favorite
        if (buttons == publishedButtons) return
        val modeIcon = when (arrangement.mode) {
            PlayMode.RepeatAll -> CommandButton.ICON_REPEAT_ALL
            PlayMode.RepeatOne -> CommandButton.ICON_REPEAT_ONE
            PlayMode.Shuffle -> CommandButton.ICON_SHUFFLE_ON
        }
        session.setMediaButtonPreferences(listOf(
            CommandButton.Builder(modeIcon).setSessionCommand(Action.CycleMode.sessionCommand)
                .setDisplayName(getString(R.string.notification_cycle_mode)).setSlots(CommandButton.SLOT_BACK_SECONDARY).build(),
            CommandButton.Builder(if (favorite == true) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
                .setSessionCommand(Action.Favorite.sessionCommand).setEnabled(favorite != null)
                .setDisplayName(
                    getString(if (favorite == true) R.string.notification_remove_favorite else R.string.notification_add_favorite),
                )
                .setSlots(CommandButton.SLOT_FORWARD_SECONDARY).build(),
        ))
        publishedButtons = buttons
    }

    private fun checkpoint() {
        if (!ready) return
        val timeline = exo.currentTimeline
        val position = exo.currentPosition.coerceAtLeast(0)
        val deadline = sleep.timer.persisted
        val prior = lastSave
        val next = if (timeline === savedTimeline && arrangement === savedArrangement && prior != null) {
            prior.copy(currentIndex = exo.currentMediaItemIndex.coerceAtLeast(0), positionMs = position, sleep = deadline)
        } else PlaybackSnapshot.capture(exo.queueView(), arrangement, position, deadline)
        savedTimeline = timeline
        savedArrangement = arrangement
        if (next != prior) {
            lastSave = next
            dependencies.save(next)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        checkpoint()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        checkpoint()
        ready = false
        scope.cancel()
        exo.removeListener(events)
        session.release()
        exo.release()
        dependencies.ring.flush(QueueEntryId.None, 0)
        super.onDestroy()
    }

    private companion object {
        val ids = EntryIds.sequential()
    }
}
