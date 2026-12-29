package com.example.livetranslate.core

import com.google.mlkit.nl.translate.TranslateLanguage
import kotlin.math.max
import kotlin.math.min

data class TextBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val isEmpty: Boolean get() = left >= right || top >= bottom

    fun union(other: TextBounds): TextBounds = TextBounds(
        left = min(left, other.left),
        top = min(top, other.top),
        right = max(right, other.right),
        bottom = max(bottom, other.bottom)
    )
}

data class ExtractedNode(
    val id: String,
    val originalText: String,
    val bounds: TextBounds
)

data class TranslatedBlock(
    val id: String,
    val originalText: String,
    val translatedText: String,
    val bounds: TextBounds,
    val backgroundColor: Int = DEFAULT_PILL_BG,
    val textColor: Int = 0xFFFFFFFF.toInt()
) {
    companion object {
        const val DEFAULT_PILL_BG: Int = 0xE6121212.toInt()
    }
}

data class LanguageOption(val code: String, val label: String)

val SUPPORTED_LANGUAGES = listOf(
    LanguageOption(TranslateLanguage.ENGLISH, "EN"),
    LanguageOption(TranslateLanguage.SPANISH, "ES"),
    LanguageOption(TranslateLanguage.JAPANESE, "JA"),
    LanguageOption(TranslateLanguage.KOREAN, "KO"),
    LanguageOption(TranslateLanguage.CHINESE, "ZH"),
    LanguageOption(TranslateLanguage.FRENCH, "FR"),
    LanguageOption(TranslateLanguage.GERMAN, "DE"),
    LanguageOption(TranslateLanguage.HINDI, "HI")
)
