package com.listen.domain

import java.text.Normalizer

private val combiningMarks = Regex("\\p{Mn}+")
private val whitespace = Regex("\\s+")

/** Accent-, case- and spacing-insensitive form shared by search and artist identity. */
internal fun fold(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(combiningMarks, "")
        .lowercase(java.util.Locale.ROOT)
        .replace(whitespace, " ")
        .trim()

internal fun collapseWhitespace(text: String): String = text.replace(whitespace, " ").trim()
