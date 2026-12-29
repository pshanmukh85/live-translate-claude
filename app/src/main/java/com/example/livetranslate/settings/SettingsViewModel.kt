package com.example.livetranslate.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.livetranslate.core.LanguageOption
import com.example.livetranslate.core.SUPPORTED_LANGUAGES
import com.example.livetranslate.data.UserPreferencesRepository
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class InstalledAppInfo(
    val packageName: String,
    val appName: String
)

data class SettingsUiState(
    val languages: List<LanguageOption> = SUPPORTED_LANGUAGES,
    val downloadedModels: Set<String> = emptySet(),
    val inProgressModels: Set<String> = emptySet(),
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val excludedPackages: Set<String> = emptySet(),
    val errorMessage: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesRepository: UserPreferencesRepository
) : ViewModel() {

    private val modelManager = RemoteModelManager.getInstance()
    private val downloadedModels = MutableStateFlow<Set<String>>(emptySet())
    private val inProgressModels = MutableStateFlow<Set<String>>(emptySet())
    private val installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val errorMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<SettingsUiState> = combine(
        downloadedModels,
        inProgressModels,
        installedApps,
        preferencesRepository.userPreferencesFlow,
        errorMessage
    ) { downloaded, inProgress, apps, prefs, error ->
        SettingsUiState(
            downloadedModels = downloaded,
            inProgressModels = inProgress,
            installedApps = apps,
            excludedPackages = prefs.excludedPackages,
            errorMessage = error
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    init {
        refreshDownloadedModels()
        loadInstalledApps()
    }

    fun refreshDownloadedModels() {
        viewModelScope.launch {
            runCatching {
                val models = modelManager.getDownloadedModels(TranslateRemoteModel::class.java).await()
                downloadedModels.value = models.map { it.language }.toSet()
            }.onFailure {
                errorMessage.value = "Failed to load offline models: ${it.localizedMessage}"
            }
        }
    }

    fun downloadModel(langCode: String) {
        if (langCode in inProgressModels.value) return
        viewModelScope.launch {
            inProgressModels.update { it + langCode }
            errorMessage.value = null
            try {
                val model = TranslateRemoteModel.Builder(langCode).build()
                modelManager.download(model, DownloadConditions.Builder().build()).await()
                downloadedModels.update { it + langCode }
            } catch (e: Exception) {
                errorMessage.value = "Download failed for ${langCode.uppercase()}: ${e.localizedMessage}"
            } finally {
                inProgressModels.update { it - langCode }
            }
        }
    }

    fun deleteModel(langCode: String) {
        if (langCode in inProgressModels.value) return
        viewModelScope.launch {
            inProgressModels.update { it + langCode }
            errorMessage.value = null
            try {
                val model = TranslateRemoteModel.Builder(langCode).build()
                modelManager.deleteDownloadedModel(model).await()
                downloadedModels.update { it - langCode }
            } catch (e: Exception) {
                errorMessage.value = "Delete failed for ${langCode.uppercase()}: ${e.localizedMessage}"
            } finally {
                inProgressModels.update { it - langCode }
            }
        }
    }

    fun toggleAppExclusion(packageName: String) {
        viewModelScope.launch { preferencesRepository.toggleExcludedPackage(packageName) }
    }

    private fun loadInstalledApps() {
        viewModelScope.launch {
            val apps = withContext(Dispatchers.IO) {
                val pm = context.packageManager
                val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
                    .mapNotNull { resolveInfo ->
                        val pkg = resolveInfo.activityInfo?.packageName ?: return@mapNotNull null
                        if (pkg == context.packageName) return@mapNotNull null
                        val label = resolveInfo.loadLabel(pm)?.toString() ?: pkg
                        InstalledAppInfo(packageName = pkg, appName = label)
                    }
                    .distinctBy { it.packageName }
                    .sortedBy { it.appName.lowercase() }
            }
            installedApps.value = apps
        }
    }
}
