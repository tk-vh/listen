package com.listen.app.tags

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HideImage
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.listen.app.artwork.ArtSize
import com.listen.app.artwork.ArtworkImage
import com.listen.app.ui.EmptyState
import com.listen.app.ui.LocalActions
import com.listen.app.ui.LocalAppGraph
import com.listen.app.ui.LocalContentBottom
import com.listen.app.ui.ScreenHeader
import com.listen.data.SaveOutcome
import com.listen.domain.Artwork
import com.listen.domain.Edit
import com.listen.domain.FieldValue
import com.listen.domain.LibrarySnapshot
import com.listen.domain.TagFailure
import com.listen.domain.TagPatch
import com.listen.domain.TagSheet
import com.listen.domain.TextField
import com.listen.domain.TrackId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

private sealed interface Load {
    data object Loading : Load
    data class Ready(val sheet: TagSheet) : Load
    data class Failed(val reason: String) : Load
}

private sealed interface SavePhase {
    data object Idle : SavePhase
    data object Saving : SavePhase
    data class Partial(val saved: Int, val failed: Map<TrackId, TagFailure>) : SavePhase
}

fun TextField.label(): String = when (this) {
    TextField.Title -> "Title"
    TextField.Artist -> "Artist"
    TextField.Album -> "Album"
    TextField.Genre -> "Genre"
    TextField.Year -> "Year"
    TextField.TrackNumber -> "Track number"
    TextField.DiscNumber -> "Disc number"
    TextField.Composer -> "Composer"
    TextField.Comment -> "Comment"
    TextField.Lyrics -> "Lyrics"
}

fun TagFailure.describe(): String = when (this) {
    is TagFailure.UnsupportedFormat -> "${format.name} files can't be tagged"
    is TagFailure.InvalidValue -> "${field.label()}: $reason"
    TagFailure.FileMissing -> "The file no longer exists"
    TagFailure.ReadOnly -> "The file is read-only"
    TagFailure.OutOfSpace -> "Not enough free storage to write safely"
    TagFailure.ChangedElsewhere -> "Another app changed this file; reopen the editor"
    is TagFailure.Io -> "Couldn't write the file: $message"
}

@Composable
fun TagEditorScreen(ids: List<TrackId>, onBack: () -> Unit) {
    val graph = LocalAppGraph.current
    val load by produceState<Load>(Load.Loading, ids) {
        value = try {
            if (ids.isEmpty()) Load.Failed("No songs were selected.") else Load.Ready(graph.tagEditor.load(ids))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Failed(e.message ?: e.javaClass.simpleName)
        }
    }
    when (val state = load) {
        Load.Loading -> Column(Modifier.fillMaxSize()) {
            ScreenHeader("Edit tags", onBack = onBack)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        is Load.Failed -> Column(Modifier.fillMaxSize()) {
            ScreenHeader("Edit tags", onBack = onBack)
            EmptyState(Icons.Rounded.ErrorOutline, "Couldn't read tags", state.reason)
        }
        is Load.Ready -> Editor(state.sheet, onBack)
    }
}

private val DraftSaver = listSaver<SnapshotStateMap<TextField, String>, String>(
    save = { drafts -> drafts.entries.flatMap { listOf(it.key.name, it.value) } },
    restore = { flat -> mutableStateMapOf<TextField, String>().apply { flat.chunked(2).forEach { (k, v) -> put(TextField.valueOf(k), v) } } },
)

@Composable
private fun Editor(sheet: TagSheet, onBack: () -> Unit) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshot by graph.library.snapshot.collectAsStateWithLifecycle()
    val drafts = rememberSaveable(saver = DraftSaver) { mutableStateMapOf() }
    var artwork by remember { mutableStateOf<Edit<Artwork>>(Edit.Keep) }
    var artPreview by remember { mutableStateOf<ImageBitmap?>(null) }
    var phase by remember { mutableStateOf<SavePhase>(SavePhase.Idle) }
    var pending by remember { mutableStateOf<TagPatch?>(null) }
    var consentGrants by remember { mutableIntStateOf(0) }
    val ids = sheet.tracks
    val writable = ids.count { it !in sheet.readOnly }

    fun original(field: TextField) = sheet.fields[field] ?: FieldValue.Empty
    fun edit(field: TextField): Edit<String> {
        val text = drafts[field] ?: return Edit.Keep
        return when (val before = original(field)) {
            is FieldValue.Same -> if (text.trim() == before.value) Edit.Keep else if (text.isBlank()) Edit.Clear else Edit.Set(text)
            FieldValue.Empty -> if (text.isBlank()) Edit.Keep else Edit.Set(text)
            FieldValue.Mixed -> if (text.isBlank()) Edit.Clear else Edit.Set(text)
        }
    }
    val patch = TagPatch(TextField.entries.associateWith(::edit).filterValues { it != Edit.Keep }, artwork)
    val problems = patch.problems().associateBy { it.field }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            consentGrants++
        } else {
            phase = SavePhase.Idle
            actions.notify("Listen needs your permission to change these files")
        }
    }

    fun save(request: TagPatch) {
        phase = SavePhase.Saving
        pending = request
        scope.launch {
            when (val outcome = actions.attempt { tagEditor.save(ids, request, sheet.versions) }) {
                null -> phase = SavePhase.Idle
                is SaveOutcome.NeedsConsent -> consent.launch(IntentSenderRequest.Builder(outcome.request.sender).build())
                is SaveOutcome.Done -> if (outcome.failed.isEmpty()) {
                    actions.notify(if (outcome.saved.size == 1) "Tags saved" else "Saved ${outcome.saved.size} files")
                    onBack()
                } else {
                    phase = SavePhase.Partial(outcome.saved.size, outcome.failed)
                }
            }
        }
    }

    LaunchedEffect(consentGrants) {
        if (consentGrants > 0) pending?.let(::save)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val decoded = withContext(Dispatchers.IO) { decodeArtwork(context, uri) }
            if (decoded == null) {
                actions.notify("Couldn't read that image")
            } else {
                artwork = Edit.Set(decoded.first)
                artPreview = decoded.second
            }
        }
    }

    val saving = phase == SavePhase.Saving
    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenHeader(
            title = if (ids.size == 1) "Edit tags" else "Edit ${ids.size} songs",
            subtitle = if (ids.size == 1) snapshot[ids.single()]?.title else "Changes apply to every selected file",
            onBack = onBack,
        ) {
            Button(
                onClick = { save(patch) },
                enabled = !saving && !patch.isEmpty && problems.isEmpty() && writable > 0,
            ) {
                if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Save")
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = LocalContentBottom.current),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (sheet.readOnly.isNotEmpty()) {
                FailureCard(
                    title = if (writable == 0) "These files can't be edited" else "${sheet.readOnly.size} of ${ids.size} files can't be edited",
                    failures = sheet.readOnly,
                    snapshot = snapshot,
                    icon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                )
            }
            (phase as? SavePhase.Partial)?.let { partial ->
                FailureCard(
                    title = "Saved ${partial.saved}, ${partial.failed.size} failed",
                    failures = partial.failed,
                    snapshot = snapshot,
                    icon = { Icon(Icons.Rounded.ErrorOutline, contentDescription = null) },
                )
            }
            CoverEditor(
                existing = ids.firstOrNull()?.let { snapshot[it] }?.art?.takeIf { sheet.artwork != FieldValue.Empty },
                mixed = sheet.artwork == FieldValue.Mixed,
                artwork = artwork,
                preview = artPreview,
                onPick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onRemove = {
                    artwork = Edit.Clear
                    artPreview = null
                },
                onRevert = {
                    artwork = Edit.Keep
                    artPreview = null
                },
            )
            TextField.entries.forEach { field ->
                val before = original(field)
                val touched = field in drafts
                val problem = problems[field]
                val intent = edit(field)
                OutlinedTextField(
                    value = drafts[field] ?: (before as? FieldValue.Same)?.value.orEmpty(),
                    onValueChange = { drafts[field] = it },
                    label = { Text(field.label()) },
                    placeholder = if (before == FieldValue.Mixed) ({ Text("Mixed values") }) else null,
                    supportingText = when {
                        problem != null -> ({ Text(problem.reason) })
                        intent == Edit.Clear -> ({ Text(if (ids.size == 1) "Will be cleared" else "Will be cleared in all ${ids.size} files") })
                        before == FieldValue.Mixed && !touched -> ({ Text("Different in each file; leave empty to keep them") })
                        else -> null
                    },
                    isError = problem != null,
                    singleLine = !field.multiline,
                    minLines = if (field.multiline) 3 else 1,
                    keyboardOptions = KeyboardOptions(keyboardType = if (field == TextField.Year) KeyboardType.Number else KeyboardType.Text),
                    trailingIcon = if (touched) {
                        { IconButton(onClick = { drafts.remove(field) }) { Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Revert ${field.label()}") } }
                    } else {
                        null
                    },
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun CoverEditor(
    existing: com.listen.domain.ArtKey?,
    mixed: Boolean,
    artwork: Edit<Artwork>,
    preview: ImageBitmap?,
    onPick: () -> Unit,
    onRemove: () -> Unit,
    onRevert: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val shape = RoundedCornerShape(18.dp)
        Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
            when {
                artwork is Edit.Set && preview != null ->
                    Image(preview, contentDescription = "New cover", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant, shape))
                artwork == Edit.Clear || existing == null -> Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant, shape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.HideImage, contentDescription = "No cover", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                else -> ArtworkImage(existing, Modifier.fillMaxSize(), size = ArtSize.Thumb, shape = shape)
            }
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text("Cover art", style = MaterialTheme.typography.titleMedium)
            Text(
                when {
                    artwork is Edit.Set -> "New image will be embedded"
                    artwork == Edit.Clear -> "Cover will be removed"
                    mixed -> "Covers differ between files"
                    existing == null -> "No embedded cover"
                    else -> "Embedded in the file"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilledTonalButton(onClick = onPick) {
                    Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Choose")
                }
                if (artwork == Edit.Keep) {
                    TextButton(onClick = onRemove, enabled = existing != null || mixed) { Text("Remove") }
                } else {
                    TextButton(onClick = onRevert) { Text("Undo") }
                }
            }
        }
    }
}

@Composable
private fun FailureCard(title: String, failures: Map<TrackId, TagFailure>, snapshot: LibrarySnapshot, icon: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                icon()
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall)
            }
            failures.entries.take(8).forEach { (id, failure) ->
                Text(
                    "${snapshot[id]?.title ?: "Song ${id.raw}"}: ${failure.describe()}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (failures.size > 8) Text("and ${failures.size - 8} more", style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Downscales a picked image to at most 1000 px and re-encodes it as JPEG for embedding. */
private fun decodeArtwork(context: Context, uri: Uri): Pair<Artwork, ImageBitmap>? = try {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        null
    } else {
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_COVER_PX) sample *= 2
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
        decoded?.let { full ->
            val scale = MAX_COVER_PX.toFloat() / max(full.width, full.height)
            val bitmap = if (scale < 1f) Bitmap.createScaledBitmap(full, (full.width * scale).roundToInt(), (full.height * scale).roundToInt(), true) else full
            val bytes = ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                out.toByteArray()
            }
            Artwork(bytes, "image/jpeg") to bitmap.asImageBitmap()
        }
    }
} catch (e: Exception) {
    null
}

private const val MAX_COVER_PX = 1000
