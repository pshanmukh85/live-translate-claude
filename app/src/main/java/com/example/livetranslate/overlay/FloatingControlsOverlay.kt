package com.example.livetranslate.overlay

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.livetranslate.core.SUPPORTED_LANGUAGES
import com.example.livetranslate.core.TranslationSessionController

@Composable
fun FloatingQuickSettingsBubble(
    sessionController: TranslationSessionController,
    onDrag: (dx: Float, dy: Float) -> Unit,
    onDragEnd: () -> Unit,
    onRequestOcrPermission: () -> Unit,
    onCloseOverlay: () -> Unit
) {
    val isActive by sessionController.isActive.collectAsState()
    val sourceLang by sessionController.sourceLang.collectAsState()
    val targetLang by sessionController.targetLang.collectAsState()
    val isOcrEnabled by sessionController.isOcrFallbackEnabled.collectAsState()
    val isDownloading by sessionController.isDownloadingModel.collectAsState()

    var isExpanded by remember { mutableStateOf(false) }
    var activePicker by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(28.dp))
            .background(Color(0xEB1E1E1E))
            .padding(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (isActive) Color(0xFF1A73E8) else Color(0xFF424242))
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragEnd = { onDragEnd() },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                onDrag(dragAmount.x, dragAmount.y)
                            }
                        )
                    }
                    .clickable {
                        isExpanded = !isExpanded
                        if (!isExpanded) activePicker = null
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Translate,
                    contentDescription = "Toggle Controls",
                    tint = Color.White,
                    modifier = Modifier.size(22.dp)
                )
            }

            AnimatedVisibility(visible = isExpanded) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(end = 4.dp)
                ) {
                    LanguageChip(
                        label = sourceLang.uppercase(),
                        selected = activePicker == "source",
                        onClick = { activePicker = if (activePicker == "source") null else "source" }
                    )
                    IconButton(
                        onClick = { sessionController.swapLanguages() },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SwapHoriz,
                            contentDescription = "Swap",
                            tint = Color.LightGray,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    LanguageChip(
                        label = targetLang.uppercase(),
                        selected = activePicker == "target",
                        onClick = { activePicker = if (activePicker == "target") null else "target" }
                    )
                    IconButton(
                        onClick = { sessionController.toggleActive() },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = if (isActive) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isActive) "Pause" else "Resume",
                            tint = if (isActive) Color(0xFF8AB4F8) else Color.White
                        )
                    }
                    LanguageChip(
                        label = "OCR",
                        selected = isOcrEnabled,
                        onClick = {
                            if (isOcrEnabled) {
                                sessionController.setOcrFallback(false)
                            } else {
                                onRequestOcrPermission()
                            }
                        }
                    )
                    if (isOcrEnabled) {
                        LanguageChip(
                            label = "Scan",
                            selected = true,
                            onClick = { sessionController.requestOcrScan() }
                        )
                    }
                    IconButton(
                        onClick = onCloseOverlay,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = Color(0xFFF28B82)
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = isDownloading) {
            Row(
                modifier = Modifier.padding(top = 6.dp, start = 8.dp, end = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = Color(0xFF8AB4F8)
                )
                Text(
                    text = "Downloading language pack...",
                    color = Color.White,
                    fontSize = 11.sp
                )
            }
        }

        AnimatedVisibility(visible = isExpanded && activePicker != null) {
            Row(
                modifier = Modifier
                    .padding(top = 6.dp, start = 4.dp, end = 4.dp)
                    .widthIn(max = 280.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SUPPORTED_LANGUAGES.forEach { lang ->
                    val isCurrent = (activePicker == "source" && lang.code == sourceLang) ||
                        (activePicker == "target" && lang.code == targetLang)

                    LanguageChip(
                        label = lang.label,
                        selected = isCurrent,
                        onClick = {
                            if (activePicker == "source") {
                                sessionController.setLanguages(lang.code, targetLang)
                            } else {
                                sessionController.setLanguages(sourceLang, lang.code)
                            }
                            activePicker = null
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun LanguageChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color(0xFF1A73E8) else Color(0xFF333333))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
