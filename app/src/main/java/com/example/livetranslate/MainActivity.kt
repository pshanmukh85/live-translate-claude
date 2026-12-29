package com.example.livetranslate

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.livetranslate.extraction.LiveTranslateAccessibilityService
import com.example.livetranslate.overlay.OverlayForegroundService
import com.example.livetranslate.settings.SettingsScreen
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                var showSettings by remember { mutableStateOf(false) }
                Surface(modifier = Modifier.fillMaxSize()) {
                    if (showSettings) {
                        SettingsScreen(onNavigateBack = { showSettings = false })
                    } else {
                        PermissionOnboardingScreen(onOpenSettings = { showSettings = true })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionOnboardingScreen(onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasOverlayPerm by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasAccessibilityPerm by remember { mutableStateOf(isAccessibilityEnabled(context)) }
    var hasNotificationPerm by remember { mutableStateOf(hasPostNotificationPerm(context)) }
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPerm = Settings.canDrawOverlays(context)
                hasAccessibilityPerm = isAccessibilityEnabled(context)
                hasNotificationPerm = hasPostNotificationPerm(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasNotificationPerm = granted }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val intent = Intent(context, OverlayForegroundService::class.java).apply {
                action = OverlayForegroundService.ACTION_START_OCR_FALLBACK
                putExtra(OverlayForegroundService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(OverlayForegroundService.EXTRA_RESULT_DATA, result.data)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Live Translate Setup") },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            PermissionStepCard(
                title = "1. Display Over Other Apps",
                description = "Required to render the floating bubble and translated text pills.",
                isGranted = hasOverlayPerm,
                onAction = {
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                    )
                }
            )

            PermissionStepCard(
                title = "2. Accessibility Service",
                description = "Reads visible on-screen text for fast, offline UI translation.",
                isGranted = hasAccessibilityPerm,
                onAction = { showAccessibilityDisclosure = true }
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                PermissionStepCard(
                    title = "3. Notifications",
                    description = "Keeps the translation overlay running reliably in the background.",
                    isGranted = hasNotificationPerm,
                    onAction = { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            Button(
                onClick = {
                    val intent = Intent(context, OverlayForegroundService::class.java).apply {
                        action = OverlayForegroundService.ACTION_START_OVERLAY
                    }
                    ContextCompat.startForegroundService(context, intent)
                },
                enabled = hasOverlayPerm && hasAccessibilityPerm && hasNotificationPerm,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Launch Floating Overlay")
            }

            OutlinedButton(
                onClick = {
                    val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    mediaProjectionLauncher.launch(
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            mgr.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                        } else {
                            mgr.createScreenCaptureIntent()
                        }
                    )
                },
                enabled = hasOverlayPerm && hasNotificationPerm,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Enable OCR Fallback (Games & Images)")
            }
        }
    }

    if (showAccessibilityDisclosure) {
        AlertDialog(
            onDismissRequest = { showAccessibilityDisclosure = false },
            title = { Text("Accessibility Service Disclosure") },
            text = {
                Text(
                    "Live Translate uses Android's AccessibilityService API solely to read " +
                        "visible text on your screen so it can translate it in real time. " +
                        "Passwords and excluded apps are ignored, and translation runs locally on your device."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showAccessibilityDisclosure = false
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }) { Text("Agree & Open Settings") }
            },
            dismissButton = {
                TextButton(onClick = { showAccessibilityDisclosure = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun PermissionStepCard(
    title: String,
    description: String,
    isGranted: Boolean,
    onAction: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(4.dp))
                Text(description, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Button(onClick = onAction, enabled = !isGranted) {
                Text(if (isGranted) "Granted" else "Enable")
            }
        }
    }
}

private fun isAccessibilityEnabled(context: Context): Boolean {
    val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
    val enabledServices = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
    return enabledServices.any {
        it.resolveInfo.serviceInfo.packageName == context.packageName &&
            it.resolveInfo.serviceInfo.name == LiveTranslateAccessibilityService::class.java.name
    }
}

private fun hasPostNotificationPerm(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else true
}
