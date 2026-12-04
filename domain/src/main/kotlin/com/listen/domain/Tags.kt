package com.listen.domain

/**
 * The editable text fields, one registry. The editor UI iterates [entries]; the tag codec mapping is
 * an exhaustive `when` over it, so a new field fails to compile until the codec handles it.
 */
enum class TextField(val multiline: Boolean = false) {
    Title,
    Artist,

    /** Raw tag text only, so "edit all metadata" holds. Never read into [Track], sorted, grouped or navigated. */
    Album,
    Genre,
    Year,
    TrackNumber,
    DiscNumber,
    Composer,
    Comment(multiline = true),
    Lyrics(multiline = true);

    /** Validates a non-blank value: Year is 1..9999, numbers are "3" or "3/12". */
    fun validate(input: String): TagFailure.InvalidValue? {
        val value = input.trim()
        val reason = when (this) {
            Year -> if (value.toIntOrNull() in 1..9999) null else "Year must be a number from 1 to 9999"
            TrackNumber, DiscNumber -> {
                val parts = value.split('/').map { it.trim().toIntOrNull() }
                val number = parts.getOrNull(0)
                val total = parts.getOrNull(1)
                val valid = number != null && number >= 1 && when (parts.size) {
                    1 -> true
                    2 -> total != null && total >= number
                    else -> false
                }
                if (valid) null else "Use a number like 3 or 3/12"
            }
            else -> null
        }
        return reason?.let { TagFailure.InvalidValue(this, it) }
    }
}

/** Per-field intent. Keep leaves the file untouched; applying the same patch twice converges. */
sealed interface Edit<out T> {
    data object Keep : Edit<Nothing>
    data object Clear : Edit<Nothing>
    data class Set<T>(val value: T) : Edit<T>
}

/** Already downscaled by the picker. Removal is [Edit.Clear]. */
class Artwork(val bytes: ByteArray, val mime: String) {
    init {
        require(mime == "image/jpeg" || mime == "image/png") { "unsupported artwork type: $mime" }
    }
}

data class TagPatch(
    val text: Map<TextField, Edit<String>> = emptyMap(),
    val artwork: Edit<Artwork> = Edit.Keep,
) {
    /** Effective intent: absent is Keep, values are trimmed, and a blank Set is Clear. */
    fun edit(field: TextField): Edit<String> = when (val edit = text[field]) {
        null, Edit.Keep -> Edit.Keep
        Edit.Clear -> Edit.Clear
        is Edit.Set -> edit.value.trim().let { if (it.isEmpty()) Edit.Clear else Edit.Set(it) }
    }

    val isEmpty: Boolean get() = TextField.entries.all { edit(it) == Edit.Keep } && artwork == Edit.Keep

    fun problems(): List<TagFailure.InvalidValue> =
        TextField.entries.mapNotNull { field -> (edit(field) as? Edit.Set)?.let { field.validate(it.value) } }
}

/** A field's value across a selection. Mixed renders as a placeholder; editing it becomes Set. */
sealed interface FieldValue {
    data object Empty : FieldValue
    data class Same(val value: String) : FieldValue
    data object Mixed : FieldValue

    companion object {
        /** Blank and null count as empty, so one tagged and one untagged file are Mixed. */
        fun merge(values: List<String?>): FieldValue {
            val distinct = values.map { it?.trim().orEmpty() }.distinct()
            return when {
                distinct.size > 1 -> Mixed
                distinct.singleOrNull().isNullOrEmpty() -> Empty
                else -> Same(distinct.single())
            }
        }
    }
}

data class TagSheet(
    val tracks: List<TrackId>,
    val fields: Map<TextField, FieldValue>,
    /** Same("present"), Empty, or Mixed. */
    val artwork: FieldValue,
    /** Tracks that cannot be written, shown rather than silently skipped. */
    val readOnly: Map<TrackId, TagFailure>,
    /** File dateModified seen at load; a different value at save means [TagFailure.ChangedElsewhere]. */
    val versions: Map<TrackId, Long>,
)

sealed interface TagFailure {
    data class UnsupportedFormat(val format: AudioFormat) : TagFailure
    data class InvalidValue(val field: TextField, val reason: String) : TagFailure
    data object FileMissing : TagFailure
    data object ReadOnly : TagFailure
    data object OutOfSpace : TagFailure
    data object ChangedElsewhere : TagFailure
    data class Io(val message: String) : TagFailure
}
