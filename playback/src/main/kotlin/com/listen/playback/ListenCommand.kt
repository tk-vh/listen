package com.listen.playback

import android.os.Bundle
import androidx.media3.session.SessionCommand
import com.listen.domain.Elapsed
import com.listen.domain.PlayMode
import com.listen.domain.QueueEntryId
import com.listen.domain.SleepRequest
import com.listen.domain.SleepView
import com.listen.domain.TrackId
import kotlin.time.Duration

internal enum class Action {
    Play, PlayNext, Enqueue, Toggle, Next, Previous, Seek, Skip, Mode, Move, Remove, Sleep, Extend, CycleMode, Favorite, Reload;

    val sessionCommand = SessionCommand("com.listen.playback.$name", Bundle.EMPTY)
}

internal sealed class ListenCommand(val action: Action) {
    class Play(val tracks: List<TrackId>, val startAt: Int, val mode: PlayMode?) : ListenCommand(Action.Play)
    class PlayNext(val tracks: List<TrackId>) : ListenCommand(Action.PlayNext)
    class Enqueue(val tracks: List<TrackId>) : ListenCommand(Action.Enqueue)
    data object Toggle : ListenCommand(Action.Toggle)
    data object Next : ListenCommand(Action.Next)
    data object Previous : ListenCommand(Action.Previous)
    class Seek(val positionMs: Long) : ListenCommand(Action.Seek)
    class Skip(val entry: QueueEntryId) : ListenCommand(Action.Skip)
    class Mode(val mode: PlayMode) : ListenCommand(Action.Mode)
    class Move(val entry: QueueEntryId, val to: Int) : ListenCommand(Action.Move)
    class Remove(val entry: QueueEntryId) : ListenCommand(Action.Remove)
    class Sleep(val request: SleepRequest?) : ListenCommand(Action.Sleep)
    class Extend(val by: Duration) : ListenCommand(Action.Extend)
    data object CycleMode : ListenCommand(Action.CycleMode)
    data object Favorite : ListenCommand(Action.Favorite)
    data object Reload : ListenCommand(Action.Reload)

    fun arguments() = Bundle().apply {
        when (val c = this@ListenCommand) {
            is Play -> {
                putTracks(c.tracks)
                putInt("index", c.startAt)
                c.mode?.let { putString("mode", it.name) }
            }
            is PlayNext -> putTracks(c.tracks)
            is Enqueue -> putTracks(c.tracks)
            is Seek -> putLong("position", c.positionMs)
            is Skip -> putLong("entry", c.entry.raw)
            is Mode -> putString("mode", c.mode.name)
            is Move -> {
                putLong("entry", c.entry.raw)
                putInt("index", c.to)
            }
            is Remove -> putLong("entry", c.entry.raw)
            is Sleep -> when (val r = c.request) {
                null -> putString("sleep", "off")
                SleepRequest.EndOfTrack -> putString("sleep", "end")
                is SleepRequest.After -> {
                    putString("sleep", "after")
                    putString("duration", r.duration.toString())
                }
            }
            is Extend -> putString("duration", c.by.toString())
            Toggle, Next, Previous, CycleMode, Favorite, Reload -> Unit
        }
    }

    companion object {
        @Suppress("DEPRECATION") // Bundle's primitive getters substitute valid zeroes for malformed arguments.
        fun parse(command: SessionCommand, args: Bundle): ListenCommand? {
            val action = Action.entries.firstOrNull { it.sessionCommand == command } ?: return null
            fun tracks() = args.getLongArray("tracks")?.takeIf { ids -> ids.all { it >= 0 } }?.map(::TrackId)
            fun entry() = (args.get("entry") as? Long)?.takeIf { it >= 0 }?.let(::QueueEntryId)
            fun index() = args.get("index") as? Int
            fun mode() = PlayMode.entries.find { it.name == args.getString("mode") }
            fun duration() = args.getString("duration")?.let(Duration::parseOrNull)
            return when (action) {
                Action.Play -> Play(tracks() ?: return null, index() ?: return null, if (args.containsKey("mode")) mode() ?: return null else null)
                Action.PlayNext -> PlayNext(tracks() ?: return null)
                Action.Enqueue -> Enqueue(tracks() ?: return null)
                Action.Toggle -> Toggle
                Action.Next -> Next
                Action.Previous -> Previous
                Action.Seek -> Seek(args.get("position") as? Long ?: return null)
                Action.Skip -> Skip(entry() ?: return null)
                Action.Mode -> Mode(mode() ?: return null)
                Action.Move -> Move(entry() ?: return null, index() ?: return null)
                Action.Remove -> Remove(entry() ?: return null)
                Action.Sleep -> Sleep(when (args.getString("sleep")) {
                    "off" -> null
                    "end" -> SleepRequest.EndOfTrack
                    "after" -> SleepRequest.After(duration()?.takeIf { it.isPositive() && it.isFinite() } ?: return null)
                    else -> return null
                })
                Action.Extend -> Extend(duration()?.takeIf { it.isFinite() } ?: return null)
                Action.CycleMode -> CycleMode
                Action.Favorite -> Favorite
                Action.Reload -> Reload
            }
        }

        private fun Bundle.putTracks(tracks: List<TrackId>) = putLongArray("tracks", LongArray(tracks.size) { tracks[it].raw })
    }
}

internal object SessionExtras {
    fun encode(mode: PlayMode, sleep: SleepView) = Bundle().apply {
        putString("mode", mode.name)
        when (sleep) {
            SleepView.Off -> putString("sleep", "off")
            SleepView.EndOfTrack -> putString("sleep", "end")
            is SleepView.Until -> {
                putString("sleep", "until")
                putLong("deadline", sleep.deadline.ms)
                putBoolean("fading", sleep.fading)
            }
        }
    }

    fun decode(extras: Bundle): Pair<PlayMode, SleepView> {
        val mode = PlayMode.entries.find { it.name == extras.getString("mode") } ?: PlayMode.RepeatAll
        val sleep = when (extras.getString("sleep")) {
            "end" -> SleepView.EndOfTrack
            "until" -> SleepView.Until(Elapsed(extras.getLong("deadline")), extras.getBoolean("fading"))
            else -> SleepView.Off
        }
        return mode to sleep
    }
}
