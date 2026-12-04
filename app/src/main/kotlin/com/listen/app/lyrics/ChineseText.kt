package com.listen.app.lyrics

import android.icu.text.Transliterator

/** Traditional Han becomes Simplified. Japanese lyrics with kana are left untouched. */
internal object ChineseText {
    private val traditionalToSimplified =
        runCatching { Transliterator.getInstance("Traditional-Simplified") }.getOrNull()

    fun simplified(text: String): String {
        if (text.isEmpty() || text.any { it in '\u3040'..'\u30ff' }) return text
        return traditionalToSimplified?.transliterate(text) ?: text
    }
}
