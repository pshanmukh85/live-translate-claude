package com.example.livetranslate.android

import android.graphics.Rect
import com.example.livetranslate.core.TextBounds

fun Rect.toTextBounds(): TextBounds = TextBounds(
    left = left,
    top = top,
    right = right,
    bottom = bottom
)

fun TextBounds.toAndroidRect(): Rect = Rect(left, top, right, bottom)
