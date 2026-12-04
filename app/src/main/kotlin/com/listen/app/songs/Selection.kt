package com.listen.app.songs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import com.listen.domain.TrackId

/** Batch mode is a state, not a flag next to an id set: Off has no ids, On always has at least one. */
sealed interface Selection {
    data object Off : Selection

    data class On(val ids: Set<TrackId>) : Selection

    fun toggle(id: TrackId): Selection = when (this) {
        Off -> On(setOf(id))
        is On -> (if (id in ids) ids - id else ids + id).let { if (it.isEmpty()) Off else On(it) }
    }

    operator fun contains(id: TrackId): Boolean = this is On && id in ids

    companion object {
        fun of(ids: Collection<TrackId>): Selection = if (ids.isEmpty()) Off else On(ids.toSet())
    }
}

private val SelectionSaver = Saver<MutableState<Selection>, LongArray>(
    save = { state -> (state.value as? Selection.On)?.ids?.map { it.raw }?.toLongArray() ?: LongArray(0) },
    restore = { raw -> mutableStateOf(Selection.of(raw.map(::TrackId))) },
)

@Composable
fun rememberSelection(): MutableState<Selection> = rememberSaveable(saver = SelectionSaver) { mutableStateOf(Selection.Off) }
