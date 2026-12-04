package com.listen.data

import android.database.ContentObserver
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.listen.domain.BlacklistRule
import com.listen.domain.Library
import com.listen.domain.LibrarySnapshot
import com.listen.domain.ScanReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class LibraryImpl(
    private val db: ListenDatabase,
    private val scanner: MediaStoreScanner,
    private val scope: CoroutineScope,
) : Library {
    override val snapshot: StateFlow<LibrarySnapshot> =
        combine(db.tracks().observePresent(), db.rules().observeAll()) { rows, rules ->
            LibrarySnapshot.build(rows.map { it.toTrack() }, rules.mapNotNull { it.toRule() })
        }
            .flowOn(Dispatchers.Default)
            .stateIn(scope, SharingStarted.Eagerly, LibrarySnapshot.Empty)

    private val gate = Mutex()
    private var running: Deferred<Result<ScanReport>>? = null

    /** Initial scan, then a rescan 2 s after MediaStore stops reporting changes. */
    @OptIn(FlowPreview::class)
    fun start() {
        scope.launch {
            rescanQuietly()
            mediaChanges().debounce(DEBOUNCE_MS).collect { rescanQuietly() }
        }
    }

    /** The scan runs in the app scope, so a cancelled caller does not cancel the callers that joined it. */
    override suspend fun rescan(): ScanReport = gate.withLock {
        running ?: scope.async(Dispatchers.IO) {
            try {
                runCatching { scanner.scan() }
            } finally {
                gate.withLock { running = null }
            }
        }.also { running = it }
    }.await().getOrThrow()

    override suspend fun blacklist(rules: Collection<BlacklistRule>) {
        db.rules().insert(rules.distinct().map(BlacklistRuleEntity::of))
    }

    override suspend fun restore(rules: Collection<BlacklistRule>) {
        db.rules().deleteAll(rules.distinct().map(BlacklistRuleEntity::of))
    }

    private suspend fun rescanQuietly() {
        try {
            rescan()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "scan failed", e)
        }
    }

    private fun mediaChanges() = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        val resolver = scanner.resolver
        val uris = buildSet {
            add(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
            if (Build.VERSION.SDK_INT >= 29) {
                scanner.volumes().forEach { add(MediaStore.Audio.Media.getContentUri(it)) }
            }
        }
        uris.forEach { resolver.registerContentObserver(it, true, observer) }
        awaitClose { resolver.unregisterContentObserver(observer) }
    }

    private companion object {
        const val TAG = "ListenLibrary"
        const val DEBOUNCE_MS = 2_000L
    }
}
