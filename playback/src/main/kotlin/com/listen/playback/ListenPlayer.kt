package com.listen.playback

import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player as MediaPlayer
import com.listen.domain.PlayMode
import java.util.concurrent.CopyOnWriteArraySet

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class ListenPlayer(player: MediaPlayer, private val setMode: (PlayMode) -> Unit) : ForwardingPlayer(player) {
    private val observers = CopyOnWriteArraySet<MediaPlayer.Listener>()
    private var mode = PlayMode.RepeatAll

    override fun addListener(listener: MediaPlayer.Listener) {
        super.addListener(listener)
        observers.add(listener)
    }

    override fun removeListener(listener: MediaPlayer.Listener) {
        observers.remove(listener)
        super.removeListener(listener)
    }

    fun modeChanged(newMode: PlayMode) {
        val wasShuffled = shuffleModeEnabled
        mode = newMode
        if (wasShuffled == shuffleModeEnabled) return
        val event = MediaPlayer.Events(FlagSet.Builder().add(MediaPlayer.EVENT_SHUFFLE_MODE_ENABLED_CHANGED).build())
        for (observer in observers) {
            observer.onShuffleModeEnabledChanged(shuffleModeEnabled)
            observer.onEvents(this, event)
        }
    }

    override fun getShuffleModeEnabled() = mode == PlayMode.Shuffle
    override fun setShuffleModeEnabled(enabled: Boolean) {
        if (enabled != shuffleModeEnabled) setMode(if (enabled) PlayMode.Shuffle else PlayMode.RepeatAll)
    }
    override fun setRepeatMode(repeatMode: Int) = setMode(if (repeatMode == MediaPlayer.REPEAT_MODE_ONE) PlayMode.RepeatOne else PlayMode.RepeatAll)
}
