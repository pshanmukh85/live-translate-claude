package com.example.livetranslate.core

import com.example.livetranslate.data.ProviderType
import com.example.livetranslate.data.UserPreferencesRepository
import com.google.mlkit.nl.translate.TranslateLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TranslationSessionController @Inject constructor(
    private val preferencesRepository: UserPreferencesRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isActive = MutableStateFlow(false)
    val isActive: StateFlow<Boolean> = _isActive.asStateFlow()

    private val _sourceLang = MutableStateFlow(TranslateLanguage.JAPANESE)
    val sourceLang: StateFlow<String> = _sourceLang.asStateFlow()

    private val _targetLang = MutableStateFlow(TranslateLanguage.ENGLISH)
    val targetLang: StateFlow<String> = _targetLang.asStateFlow()

    private val _providerType = MutableStateFlow(ProviderType.ML_KIT)
    val providerType: StateFlow<ProviderType> = _providerType.asStateFlow()

    private val _bubblePosition = MutableStateFlow(40 to 300)
    val bubblePosition: StateFlow<Pair<Int, Int>> = _bubblePosition.asStateFlow()

    private val _excludedPackages = MutableStateFlow<Set<String>>(emptySet())
    val excludedPackages: StateFlow<Set<String>> = _excludedPackages.asStateFlow()

    private val _isOcrFallbackEnabled = MutableStateFlow(false)
    val isOcrFallbackEnabled: StateFlow<Boolean> = _isOcrFallbackEnabled.asStateFlow()

    private val _isDownloadingModel = MutableStateFlow(false)
    val isDownloadingModel: StateFlow<Boolean> = _isDownloadingModel.asStateFlow()

    private val _currentForegroundPackage = MutableStateFlow<String?>(null)
    val currentForegroundPackage: StateFlow<String?> = _currentForegroundPackage.asStateFlow()

    private val _ocrScanRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val ocrScanRequests: SharedFlow<Unit> = _ocrScanRequests.asSharedFlow()

    private val _translatedBlocks = MutableStateFlow<List<TranslatedBlock>>(emptyList())
    val translatedBlocks: StateFlow<List<TranslatedBlock>> = _translatedBlocks.asStateFlow()

    init {
        scope.launch {
            preferencesRepository.userPreferencesFlow.collect { prefs ->
                _sourceLang.value = prefs.sourceLang
                _targetLang.value = prefs.targetLang
                _providerType.value = prefs.providerType
                _bubblePosition.value = prefs.bubbleX to prefs.bubbleY
                _excludedPackages.value = prefs.excludedPackages
            }
        }
    }

    fun toggleActive() {
        val next = !_isActive.value
        _isActive.value = next
        if (!next) clearOverlays()
    }

    fun setLanguages(source: String, target: String) {
        _sourceLang.value = source
        _targetLang.value = target
        clearOverlays()
        scope.launch { preferencesRepository.saveLanguages(source, target) }
    }

    fun swapLanguages() = setLanguages(_targetLang.value, _sourceLang.value)

    fun setProviderType(type: ProviderType) {
        _providerType.value = type
        clearOverlays()
        scope.launch { preferencesRepository.saveProviderType(type) }
    }

    fun saveBubblePosition(x: Int, y: Int) {
        _bubblePosition.value = x to y
        scope.launch { preferencesRepository.saveBubblePosition(x, y) }
    }

    fun setOcrFallback(enabled: Boolean) {
        _isOcrFallbackEnabled.value = enabled
        clearOverlays()
    }

    fun setDownloadingModel(downloading: Boolean) {
        _isDownloadingModel.value = downloading
    }

    fun updateForegroundPackage(packageName: String?) {
        _currentForegroundPackage.value = packageName
    }

    fun requestOcrScan() {
        _ocrScanRequests.tryEmit(Unit)
    }

    @Volatile var generation = 0L
        private set

    fun clearOverlays() {
        generation++
        _translatedBlocks.value = emptyList()
    }

    fun updateTranslatedBlocks(blocks: List<TranslatedBlock>) {
        if (_isActive.value) {
            _translatedBlocks.value = blocks
        }
    }
}
