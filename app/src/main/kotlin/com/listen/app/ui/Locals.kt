package com.listen.app.ui

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.listen.app.AppGraph
import com.listen.domain.ScanReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

val LocalAppGraph = staticCompositionLocalOf<AppGraph> { error("AppGraph not provided") }
val LocalActions = staticCompositionLocalOf<Actions> { error("Actions not provided") }

/** Space lists must leave at the bottom so the last row clears the nav bar and the mini player. */
val LocalContentBottom = staticCompositionLocalOf<Dp> { 0.dp }

/**
 * The one path for user-triggered writes. Work runs in the app scope so leaving a screen never
 * cancels a half-done write; the outcome or failure is reported through the shared snackbar.
 */
@Stable
class Actions(private val graph: AppGraph, val snackbar: SnackbarHostState, private val ui: CoroutineScope) {
    /** [block] returns the confirmation to show, or null for none. */
    fun launch(block: suspend AppGraph.() -> String?) {
        ui.launch { attempt { block().orEmpty() }?.takeIf { it.isNotEmpty() }?.let { snackbar.showSnackbar(it, duration = SnackbarDuration.Short) } }
    }

    fun launchUndoable(message: String, undo: suspend AppGraph.() -> Unit, block: suspend AppGraph.() -> Unit) {
        ui.launch {
            attempt(block) ?: return@launch
            val result = snackbar.showSnackbar(message, actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) attempt(undo)
        }
    }

    fun notify(message: String) {
        ui.launch { snackbar.showSnackbar(message, duration = SnackbarDuration.Short) }
    }

    /** Runs [block] in the app scope. A failure is reported in the snackbar and returns null. */
    suspend fun <T : Any> attempt(block: suspend AppGraph.() -> T): T? = try {
        graph.appScope.async { graph.block() }.await()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ui.launch { snackbar.showSnackbar("Something went wrong: ${e.message ?: e.javaClass.simpleName}") }
        null
    }
}

fun rescanMessage(report: ScanReport): String {
    val parts = buildList {
        if (report.added > 0) add("${report.added} new")
        if (report.updated + report.remapped > 0) add("${report.updated + report.remapped} updated")
        if (report.removed > 0) add("${report.removed} removed")
    }
    return if (parts.isEmpty()) "Library is up to date" else "Rescanned: " + parts.joinToString(" · ")
}
