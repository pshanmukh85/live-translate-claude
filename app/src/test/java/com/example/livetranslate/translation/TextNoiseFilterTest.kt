package com.example.livetranslate.translation

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TextNoiseFilterTest {

    @Test
    fun `filters out timestamps, numbers, and symbol noise`() {
        assertFalse(TextNoiseFilter.isTranslatable("4:11 pm"))
        assertFalse(TextNoiseFilter.isTranslatable("10:55"))
        assertFalse(TextNoiseFilter.isTranslatable("71%"))
        assertFalse(TextNoiseFilter.isTranslatable("17"))
        assertFalse(TextNoiseFilter.isTranslatable("a"))
        assertFalse(TextNoiseFilter.isTranslatable("⚡⚡ 123"))
    }

    @Test
    fun `allows normal translatable sentences and CJK text`() {
        assertTrue(TextNoiseFilter.isTranslatable("Voice call"))
        assertTrue(TextNoiseFilter.isTranslatable("Gold Coins Credited"))
        assertTrue(TextNoiseFilter.isTranslatable("リアルタイム翻訳"))
    }
}
