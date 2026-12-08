package com.listen.data

import android.database.ContentObserver
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import com.listen.domain.BlacklistRule
import com.listen.domain.Library
import com.listen.domain.LibrarySnapshot
import com.listen.domain.RenameResult
import com.listen.domain.ScanReport
import com.listen.domain.TrackId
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

internal class LibraryImpl(
    private val db: ListenDatabase,
    private val scanner: MediaStoreScanner,
    private val files: MediaFiles,
    private val scope: CoroutineScope,
) : Library {
    override val snapshot: StateFlow<LibrarySnapshot> =
        combine(db.tracks().observePresent(), db.rules().observeAll()) { rows, rules ->
            LibrarySnapshot.build(rows.map { it.toTrack() }, rules.mapNotNull { it.toRule() })
        }
            .flowOn(Dispatchers.Default)
            .stateIn(scope, SharingStarted.Eagerly, LibrarySnapshot.Empty)

    private val scanDone = MutableStateFlow(false)
    override val ready: StateFlow<Boolean> = scanDone.asStateFlow()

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

    /**
     * The scan runs in the app scope, so a cancelled caller does not cancel the callers that joined it.
     * On the first scan the result is held until [snapshot] reflects it, so the UI never shows the
     * cached index and then reorders under the post-scan state.
     */
    override suspend fun rescan(): ScanReport {
        val firstScan = !scanDone.value
        val before = if (firstScan) {
            snapshot.value.takeIf { it !== LibrarySnapshot.Empty }
                ?: withTimeoutOrNull(1_000) { snapshot.first { it !== LibrarySnapshot.Empty } }
                ?: LibrarySnapshot.Empty
        } else {
            null
        }
        val report = gate.withLock {
            running ?: scope.async(Dispatchers.IO) {
                try {
                    runCatching { scanner.scan() }
                } finally {
                    gate.withLock { running = null }
                }
            }.also { running = it }
        }.await().getOrThrow()
        if (firstScan) {
            if (!report.isEmpty && before != null) {
                withTimeoutOrNull(1_500) { snapshot.first { it !== before } }
            }
            scanDone.value = true
        }
        return report
    }

    override suspend fun blacklist(rules: Collection<BlacklistRule>) {
        db.rules().insert(rules.distinct().map(BlacklistRuleEntity::of))
    }

    override suspend fun restore(rules: Collection<BlacklistRule>) {
        db.rules().deleteAll(rules.distinct().map(BlacklistRuleEntity::of))
    }

    override suspend fun rename(trackId: TrackId, fileName: String): RenameResult = withContext(Dispatchers.IO) {
        val media = scanner.queryOne(trackId.raw) ?: return@withContext RenameResult.Failed
        val old = media.entity
        val target = old.path.renamed(fileName) ?: return@withContext RenameResult.InvalidName
        if (target == old.path) return@withContext RenameResult.Done
        // MediaStore ignores a case-only rename on case-insensitive storage.
        if (fileName.equals(old.displayName, ignoreCase = true)) return@withContext RenameResult.Failed
        // MediaStore does not refuse a taken name; it quietly picks "name (1).ext". A pending file is
        // invisible to this query, so the result is checked again after the move.
        val sibling = media.dataPath?.let { File(File(it).parentFile, fileName).path }
        if (sibling?.let(scanner::queryAt) != null) return@withContext RenameResult.NameTaken
        val uri = trackUri(old.id)
        val moved = try {
            files.rename(uri, media.dataPath, old.mime, fileName)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "rename of track ${old.id} failed", e)
            false
        }
        if (!moved) return@withContext RenameResult.Failed
        val now = scanner.queryOne(old.id)
        if (now == null) {
            // MediaStore re-indexed the file under a new id; the scan picks it up.
            rescanQuietly()
            return@withContext RenameResult.Done
        }
        if (now.entity.displayName != fileName) {
            // MediaStore picked its own name to avoid a clash with a file the query could not see.
            files.rename(uri, now.dataPath, old.mime, old.displayName)
            return@withContext RenameResult.NameTaken
        }
        db.tracks().upsert(listOf(now.entity))
        RenameResult.Done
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
