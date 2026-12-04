package com.listen.data

import android.content.Context
import androidx.room.Room
import com.listen.domain.Library
import com.listen.domain.Playlists
import com.listen.domain.ResumeStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

/** :data wiring, built once by the app graph. Startup repairs interrupted tag edits, then scans. */
class DataGraph(context: Context, appScope: CoroutineScope) {
    private val app = context.applicationContext
    private val db = Room.databaseBuilder(app, ListenDatabase::class.java, "listen.db").build()
    private val scanner = MediaStoreScanner(app, db.tracks())
    private val files = MediaFiles(app)
    private val libraryImpl = LibraryImpl(db, scanner, files, appScope)
    private val editor = TagEditorImpl(
        context = app,
        tracks = db.tracks(),
        scanner = scanner,
        files = files,
        journal = EditJournal(db.journal(), files, scanner, db.tracks()),
        staging = File(app.noBackupFilesDir, "tag-edit"),
    )

    val library: Library = libraryImpl
    val playlists: Playlists = PlaylistsImpl(db, library, appScope)
    val tagEditor: TagEditor = editor
    val resume: ResumeStore = ResumeStoreImpl(db.snapshot())
    val artworkLoader = TrackArtworkLoader(app)

    init {
        appScope.launch(Dispatchers.IO) {
            editor.recover()
            libraryImpl.start()
        }
    }
}
