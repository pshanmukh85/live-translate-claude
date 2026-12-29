package com.example.livetranslate.overlay

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import kotlin.math.floor

@Composable
fun AutoSizingOverlayText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    minFontSize: TextUnit = 8.sp,
    maxFontSize: TextUnit = 24.sp,
    lineHeightMultiplier: Float = 1.12f,
    fontWeight: FontWeight = FontWeight.Medium,
    textAlign: TextAlign = TextAlign.Start,
    contentAlignment: Alignment = Alignment.CenterStart
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = contentAlignment
    ) {
        val maxWidthPx = constraints.maxWidth
        val maxHeightPx = constraints.maxHeight

        if (maxWidthPx <= 0 || maxHeightPx <= 0 || text.isEmpty()) return@BoxWithConstraints

        val fittedStyle = remember(text, maxWidthPx, maxHeightPx, minFontSize, maxFontSize) {
            val boxHeightDp = with(density) { maxHeightPx.toDp().value }
            val allowMultiLine = boxHeightDp >= 26f

            val heightCappedMaxSp = with(density) { (maxHeightPx * 0.85f).toSp().value }
                .coerceIn(minFontSize.value, maxFontSize.value)

            var low = minFontSize.value
            var high = heightCappedMaxSp
            var bestFitSp = minFontSize.value

            while (high - low >= 0.5f) {
                val mid = (low + high) / 2f
                val candidateStyle = buildOverlayTextStyle(
                    fontSizeSp = mid,
                    lineHeightMultiplier = lineHeightMultiplier,
                    fontWeight = fontWeight,
                    textAlign = textAlign
                )

                val candidateLineHeightPx = with(density) { (mid * lineHeightMultiplier).sp.toPx() }
                val maxLines = if (allowMultiLine) {
                    floor(maxHeightPx / candidateLineHeightPx).toInt().coerceAtLeast(1)
                } else {
                    1
                }

                val layoutResult = textMeasurer.measure(
                    text = text,
                    style = candidateStyle,
                    maxLines = maxLines,
                    softWrap = allowMultiLine,
                    overflow = TextOverflow.Clip,
                    constraints = Constraints(maxWidth = maxWidthPx, maxHeight = maxHeightPx)
                )

                val fits = !layoutResult.didOverflowWidth &&
                    !layoutResult.didOverflowHeight &&
                    layoutResult.size.height <= maxHeightPx

                if (fits) {
                    bestFitSp = mid
                    low = mid + 0.5f
                } else {
                    high = mid - 0.5f
                }
            }

            val finalLineHeightPx = with(density) { (bestFitSp * lineHeightMultiplier).sp.toPx() }
            val finalMaxLines = if (allowMultiLine) {
                floor(maxHeightPx / finalLineHeightPx).toInt().coerceAtLeast(1)
            } else {
                1
            }

            FittedTextSpec(
                style = buildOverlayTextStyle(
                    fontSizeSp = bestFitSp,
                    lineHeightMultiplier = lineHeightMultiplier,
                    fontWeight = fontWeight,
                    textAlign = textAlign
                ),
                maxLines = finalMaxLines,
                softWrap = allowMultiLine
            )
        }

        Text(
            text = text,
            color = color,
            style = fittedStyle.style,
            maxLines = fittedStyle.maxLines,
            softWrap = fittedStyle.softWrap,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private data class FittedTextSpec(
    val style: TextStyle,
    val maxLines: Int,
    val softWrap: Boolean
)

private fun buildOverlayTextStyle(
    fontSizeSp: Float,
    lineHeightMultiplier: Float,
    fontWeight: FontWeight,
    textAlign: TextAlign
): TextStyle = TextStyle(
    fontSize = fontSizeSp.sp,
    lineHeight = (fontSizeSp * lineHeightMultiplier).sp,
    fontWeight = fontWeight,
    textAlign = textAlign,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.Both
    )
)
