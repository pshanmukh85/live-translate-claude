package com.example.livetranslate.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object BoundingBoxParagraphMerger {

    fun merge(nodes: List<ExtractedNode>): List<ExtractedNode> {
        if (nodes.size <= 1) return nodes
        val lines = mergeHorizontalFragments(nodes)
        return mergeVerticalLines(lines)
    }

    private fun mergeHorizontalFragments(nodes: List<ExtractedNode>): List<ExtractedNode> {
        val sorted = nodes.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        val mergedLines = mutableListOf<MutableNode>()

        for (node in sorted) {
            val target = mergedLines.lastOrNull { canMergeHorizontally(it.bounds, node.bounds) }
            if (target != null) {
                target.appendText(node.originalText, isNewLine = false)
                target.bounds = target.bounds.union(node.bounds)
            } else {
                mergedLines.add(MutableNode(node.originalText, node.bounds))
            }
        }
        return mergedLines.map { it.toExtractedNode() }
    }

    private fun mergeVerticalLines(lines: List<ExtractedNode>): List<ExtractedNode> {
        val sorted = lines.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        val paragraphs = mutableListOf<MutableNode>()

        for (line in sorted) {
            val candidate = paragraphs
                .filter { canMergeVertically(it, line.bounds) }
                .minByOrNull { abs(line.bounds.top - it.bounds.bottom) }

            if (candidate != null) {
                candidate.appendText(line.originalText, isNewLine = true)
                candidate.lastLineHeight = line.bounds.height
                candidate.bounds = candidate.bounds.union(line.bounds)
            } else {
                paragraphs.add(
                    MutableNode(
                        text = line.originalText,
                        bounds = line.bounds,
                        lastLineHeight = line.bounds.height
                    )
                )
            }
        }
        return paragraphs.map { it.toExtractedNode() }
    }

    private fun canMergeHorizontally(a: TextBounds, b: TextBounds): Boolean {
        val heightA = a.height.coerceAtLeast(1)
        val heightB = b.height.coerceAtLeast(1)

        val heightRatio = max(heightA, heightB).toFloat() / min(heightA, heightB).toFloat()
        if (heightRatio > 1.45f) return false

        val overlapY = min(a.bottom, b.bottom) - max(a.top, b.top)
        val minHeight = min(heightA, heightB)
        if (overlapY < minHeight * 0.55f) return false

        val gapX = b.left - a.right
        val avgHeight = (heightA + heightB) / 2f
        return gapX in (-minHeight * 0.25f).toInt()..(avgHeight * 1.2f).toInt()
    }

    private fun canMergeVertically(paragraph: MutableNode, nextLine: TextBounds): Boolean {
        val prevRect = paragraph.bounds
        val prevLineHeight = paragraph.lastLineHeight.coerceAtLeast(1)
        val nextLineHeight = nextLine.height.coerceAtLeast(1)

        val heightRatio = max(prevLineHeight, nextLineHeight).toFloat() /
            min(prevLineHeight, nextLineHeight).toFloat()
        if (heightRatio > 1.35f) return false

        val gapY = nextLine.top - prevRect.bottom
        val avgLineHeight = (prevLineHeight + nextLineHeight) / 2f
        if (gapY < -avgLineHeight * 0.2f || gapY > avgLineHeight * 0.65f) return false

        val overlapX = min(prevRect.right, nextLine.right) - max(prevRect.left, nextLine.left)
        val minWidth = min(prevRect.width, nextLine.width).coerceAtLeast(1)
        val hasOverlap = overlapX >= minWidth * 0.35f

        val leftAligned = abs(prevRect.left - nextLine.left) <= avgLineHeight * 1.5f
        val centerAligned = abs(prevRect.centerX - nextLine.centerX) <= avgLineHeight * 1.5f

        return hasOverlap && (leftAligned || centerAligned)
    }

    private class MutableNode(
        text: String,
        var bounds: TextBounds,
        var lastLineHeight: Int = bounds.height
    ) {
        private val builder = StringBuilder(text.trim())

        fun appendText(next: String, isNewLine: Boolean) {
            val cleanNext = next.trim()
            if (cleanNext.isEmpty()) return

            if (isNewLine && builder.endsWith("-") && cleanNext.first().isLetter()) {
                builder.deleteCharAt(builder.length - 1)
                builder.append(cleanNext)
                return
            }

            val lastChar = builder.lastOrNull()
            val firstChar = cleanNext.firstOrNull()
            if (lastChar != null && firstChar != null && (isCjk(lastChar) || isCjk(firstChar))) {
                builder.append(cleanNext)
            } else {
                builder.append(' ').append(cleanNext)
            }
        }

        fun toExtractedNode(): ExtractedNode {
            val finalText = builder.toString()
            val stableId = "${bounds.left}_${bounds.top}_${finalText.hashCode()}"
            return ExtractedNode(stableId, finalText, bounds)
        }

        private fun isCjk(c: Char): Boolean {
            val block = Character.UnicodeBlock.of(c)
            return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
                block == Character.UnicodeBlock.HIRAGANA ||
                block == Character.UnicodeBlock.KATAKANA
        }
    }
}
