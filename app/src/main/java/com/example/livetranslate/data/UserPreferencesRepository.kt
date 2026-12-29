package com.example.livetranslate.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.google.mlkit.nl.translate.TranslateLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

enum class ProviderType {
    ML_KIT,
    DEEPL,
    GOOGLE_CLOUD
}

data class UserPreferences(
    val sourceLang: String = TranslateLanguage.JAPANESE,
    val targetLang: String = TranslateLanguage.ENGLISH,
    val providerType: ProviderType = ProviderType.ML_KIT,
    val bubbleX: Int = 40,
    val bubbleY: Int = 300,
    val excludedPackages: Set<String> = emptySet()
)

@Singleton
class UserPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    private object Keys {
        val SOURCE_LANG = stringPreferencesKey("source_lang")
        val TARGET_LANG = stringPreferencesKey("target_lang")
        val PROVIDER_TYPE = stringPreferencesKey("provider_type")
        val BUBBLE_X = intPreferencesKey("bubble_x")
        val BUBBLE_Y = intPreferencesKey("bubble_y")
        val EXCLUDED_PACKAGES = stringSetPreferencesKey("excluded_packages")
    }

    val userPreferencesFlow: Flow<UserPreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs ->
            val providerName = prefs[Keys.PROVIDER_TYPE] ?: ProviderType.ML_KIT.name
            val provider = runCatching { ProviderType.valueOf(providerName) }
                .getOrDefault(ProviderType.ML_KIT)

            UserPreferences(
                sourceLang = prefs[Keys.SOURCE_LANG] ?: TranslateLanguage.JAPANESE,
                targetLang = prefs[Keys.TARGET_LANG] ?: TranslateLanguage.ENGLISH,
                providerType = provider,
                bubbleX = prefs[Keys.BUBBLE_X] ?: 40,
                bubbleY = prefs[Keys.BUBBLE_Y] ?: 300,
                excludedPackages = prefs[Keys.EXCLUDED_PACKAGES] ?: emptySet()
            )
        }

    suspend fun saveLanguages(sourceLang: String, targetLang: String) {
        dataStore.edit { prefs ->
            prefs[Keys.SOURCE_LANG] = sourceLang
            prefs[Keys.TARGET_LANG] = targetLang
        }
    }

    suspend fun saveProviderType(providerType: ProviderType) {
        dataStore.edit { prefs -> prefs[Keys.PROVIDER_TYPE] = providerType.name }
    }

    suspend fun saveBubblePosition(x: Int, y: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.BUBBLE_X] = x
            prefs[Keys.BUBBLE_Y] = y
        }
    }

    suspend fun toggleExcludedPackage(packageName: String) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.EXCLUDED_PACKAGES] ?: emptySet()
            prefs[Keys.EXCLUDED_PACKAGES] = if (packageName in current) {
                current - packageName
            } else {
                current + packageName
            }
        }
    }
}
