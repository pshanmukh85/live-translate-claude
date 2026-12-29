package com.example.livetranslate.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BoundingBoxParagraphMergerTest {

    private fun node(text: String, left: Int, top: Int, right: Int, bottom: Int) =
        ExtractedNode("${left}_${top}_${text.hashCode()}", text, TextBounds(left, top, right, bottom))

    @Test
    fun `merges multi-line paragraph into single block`() {
        val input = listOf(
            node("The quick brown fox", 20, 100, 400, 130),
            node("jumps over the", 20, 140, 360, 170),
            node("lazy dog.", 20, 180, 220, 210)
        )
        val result = BoundingBoxParagraphMerger.merge(input)
        assertEquals(1, result.size)
        assertEquals("The quick brown fox jumps over the lazy dog.", result[0].originalText)
        assertEquals(TextBounds(20, 100, 400, 210), result[0].bounds)
    }

    @Test
    fun `keeps two-column layout separate`() {
        val input = listOf(
            node("Left column line 1", 20, 100, 220, 130),
            node("Left column line 2", 20, 140, 210, 170),
            node("Right column line 1", 300, 100, 500, 130),
            node("Right column line 2", 300, 140, 490, 170)
        )
        val result = BoundingBoxParagraphMerger.merge(input)
        assertEquals(2, result.size)
    }

    @Test
    fun `joins hyphenated and CJK lines cleanly`() {
        val hyphen = BoundingBoxParagraphMerger.merge(
            listOf(node("Real-time trans-", 20, 100, 300, 130), node("lation works.", 20, 140, 340, 170))
        )
        assertEquals("Real-time translation works.", hyphen[0].originalText)

        val cjk = BoundingBoxParagraphMerger.merge(
            listOf(node("リアルタイム", 20, 100, 260, 130), node("翻訳アプリ", 20, 140, 240, 170))
        )
        assertEquals("リアルタイム翻訳アプリ", cjk[0].originalText)
    }
}
