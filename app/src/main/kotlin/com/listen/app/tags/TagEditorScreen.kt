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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.listen.app.R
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

@Composable
fun TextField.label(): String = stringResource(
    when (this) {
        TextField.Title -> R.string.field_title
        TextField.Artist -> R.string.field_artist
        TextField.Album -> R.string.field_album
        TextField.Genre -> R.string.field_genre
        TextField.Year -> R.string.field_year
        TextField.TrackNumber -> R.string.field_track_number
        TextField.DiscNumber -> R.string.field_disc_number
        TextField.Composer -> R.string.field_composer
        TextField.Comment -> R.string.field_comment
        TextField.Lyrics -> R.string.field_lyrics
    },
)

/** :domain words validation failures in English; the field identifies which rule failed. */
@Composable
private fun TagFailure.InvalidValue.reasonText(): String = when (field) {
    TextField.Year -> stringResource(R.string.tag_invalid_year)
    TextField.TrackNumber, TextField.DiscNumber -> stringResource(R.string.tag_invalid_number)
    else -> reason
}

@Composable
fun TagFailure.describe(): String = when (this) {
    is TagFailure.UnsupportedFormat -> stringResource(R.string.tag_unsupported_format, format.name)
    is TagFailure.InvalidValue -> stringResource(R.string.label_value, field.label(), reasonText())
    TagFailure.FileMissing -> stringResource(R.string.tag_file_missing)
    TagFailure.ReadOnly -> stringResource(R.string.tag_read_only)
    TagFailure.OutOfSpace -> stringResource(R.string.tag_out_of_space)
    TagFailure.ChangedElsewhere -> stringResource(R.string.tag_changed_elsewhere)
    is TagFailure.Io -> stringResource(R.string.tag_io_error, message)
}

@Composable
fun TagEditorScreen(ids: List<TrackId>, onBack: () -> Unit) {
    val graph = LocalAppGraph.current
    val context = LocalContext.current
    val load by produceState<Load>(Load.Loading, ids) {
        value = try {
            if (ids.isEmpty()) Load.Failed(context.getString(R.string.no_songs_selected)) else Load.Ready(graph.tagEditor.load(ids))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Failed(e.message ?: e.javaClass.simpleName)
        }
    }
    when (val state = load) {
        Load.Loading -> Column(Modifier.fillMaxSize()) {
            ScreenHeader(stringResource(R.string.edit_tags), onBack = onBack)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        is Load.Failed -> Column(Modifier.fillMaxSize()) {
            ScreenHeader(stringResource(R.string.edit_tags), onBack = onBack)
            EmptyState(Icons.Rounded.ErrorOutline, stringResource(R.string.couldnt_read_tags), state.reason)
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
            actions.notify(context.getString(R.string.tag_consent_denied))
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
                    actions.notify(if (outcome.saved.size == 1) context.getString(R.string.tags_saved) else context.getString(R.string.saved_files, outcome.saved.size))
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
                actions.notify(context.getString(R.string.couldnt_read_image))
            } else {
                artwork = Edit.Set(decoded.first)
                artPreview = decoded.second
            }
        }
    }

    val saving = phase == SavePhase.Saving
    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenHeader(
            title = if (ids.size == 1) stringResource(R.string.edit_tags) else stringResource(R.string.edit_songs, ids.size),
            subtitle = if (ids.size == 1) snapshot[ids.single()]?.title else stringResource(R.string.changes_apply_to_all),
            onBack = onBack,
        ) {
            Button(
                onClick = { save(patch) },
                enabled = !saving && !patch.isEmpty && problems.isEmpty() && writable > 0,
            ) {
                if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(stringResource(R.string.save))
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
                    title = if (writable == 0) stringResource(R.string.files_cant_be_edited) else stringResource(R.string.some_files_cant_be_edited, sheet.readOnly.size, ids.size),
                    failures = sheet.readOnly,
                    snapshot = snapshot,
                    icon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                )
            }
            (phase as? SavePhase.Partial)?.let { partial ->
                FailureCard(
                    title = stringResource(R.string.saved_partial, partial.saved, partial.failed.size),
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
                    placeholder = if (before == FieldValue.Mixed) ({ Text(stringResource(R.string.mixed_values)) }) else null,
                    supportingText = when {
                        problem != null -> ({ Text(problem.reasonText()) })
                        intent == Edit.Clear -> ({ Text(if (ids.size == 1) stringResource(R.string.will_be_cleared) else stringResource(R.string.will_be_cleared_all, ids.size)) })
                        before == FieldValue.Mixed && !touched -> ({ Text(stringResource(R.string.mixed_hint)) })
                        else -> null
                    },
                    isError = problem != null,
                    singleLine = !field.multiline,
                    minLines = if (field.multiline) 3 else 1,
                    keyboardOptions = KeyboardOptions(keyboardType = if (field == TextField.Year) KeyboardType.Number else KeyboardType.Text),
                    trailingIcon = if (touched) {
                        { IconButton(onClick = { drafts.remove(field) }) { Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = stringResource(R.string.revert_field, field.label())) } }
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
                    Image(preview, contentDescription = stringResource(R.string.new_cover), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant, shape))
                artwork == Edit.Clear || existing == null -> Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant, shape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.HideImage, contentDescription = stringResource(R.string.no_cover), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                else -> ArtworkImage(existing, Modifier.fillMaxSize(), size = ArtSize.Thumb, shape = shape)
            }
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(stringResource(R.string.cover_art), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(
                    when {
                        artwork is Edit.Set -> R.string.cover_new
                        artwork == Edit.Clear -> R.string.cover_removed
                        mixed -> R.string.cover_mixed
                        existing == null -> R.string.cover_none
                        else -> R.string.cover_embedded
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilledTonalButton(onClick = onPick) {
                    Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.choose))
                }
                if (artwork == Edit.Keep) {
                    TextButton(onClick = onRemove, enabled = existing != null || mixed) { Text(stringResource(R.string.remove)) }
                } else {
                    TextButton(onClick = onRevert) { Text(stringResource(R.string.undo)) }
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
                    stringResource(R.string.label_value, snapshot[id]?.title ?: stringResource(R.string.song_fallback, id.raw), failure.describe()),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (failures.size > 8) Text(stringResource(R.string.and_more, failures.size - 8), style = MaterialTheme.typography.bodySmall)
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
