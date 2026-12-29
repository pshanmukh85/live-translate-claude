package com.example.livetranslate.translation

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicLong

class CoroutineRateLimiter(
    private val maxRequestsPerWindow: Int = 5,
    private val windowMs: Long = 1_000L
) {
    private val mutex = Mutex()
    private val timestamps = ArrayDeque<Long>()

    suspend fun acquire() {
        var waitTimeMs = 0L
        mutex.withLock {
            val now = System.currentTimeMillis()
            while (timestamps.isNotEmpty() && now - timestamps.first() >= windowMs) {
                timestamps.removeFirst()
            }
            if (timestamps.size >= maxRequestsPerWindow) {
                waitTimeMs = windowMs - (now - timestamps.first())
            } else {
                timestamps.addLast(now)
            }
        }
        if (waitTimeMs > 0L) {
            delay(waitTimeMs)
            acquire()
        }
    }
}

interface CloudTranslateBackend {
    suspend fun translateBatch(
        client: HttpClient,
        texts: List<String>,
        sourceLang: String,
        targetLang: String
    ): List<String>
}

@Serializable
private data class DeepLRequest(
    val text: List<String>,
    @SerialName("source_lang") val sourceLang: String? = null,
    @SerialName("target_lang") val targetLang: String,
    @SerialName("model_type") val modelType: String = "latency_optimized"
)

@Serializable
private data class DeepLResponse(val translations: List<DeepLItem>)

@Serializable
private data class DeepLItem(val text: String)

class DeepLBackend(
    private val apiKey: String,
    isFreeTier: Boolean = true
) : CloudTranslateBackend {

    private val endpoint = if (isFreeTier) {
        "https://api-free.deepl.com/v2/translate"
    } else {
        "https://api.deepl.com/v2/translate"
    }

    override suspend fun translateBatch(
        client: HttpClient,
        texts: List<String>,
        sourceLang: String,
        targetLang: String
    ): List<String> {
        val response = client.post(endpoint) {
            header(HttpHeaders.Authorization, "DeepL-Auth-Key $apiKey")
            contentType(ContentType.Application.Json)
            setBody(
                DeepLRequest(
                    text = texts,
                    sourceLang = sourceLang.uppercase(),
                    targetLang = targetLang.uppercase()
                )
            )
        }
        if (!response.status.isSuccess()) {
            throw CloudApiException(response.status.value, "DeepL HTTP ${response.status.value}")
        }
        return response.body<DeepLResponse>().translations.map { it.text }
    }
}

@Serializable
private data class GoogleTranslateRequest(
    val q: List<String>,
    val source: String,
    val target: String,
    val format: String = "text"
)

@Serializable
private data class GoogleTranslateResponse(val data: GoogleTranslateData)

@Serializable
private data class GoogleTranslateData(val translations: List<GoogleTranslatedItem>)

@Serializable
private data class GoogleTranslatedItem(val translatedText: String)

class GoogleCloudBackend(private val apiKey: String) : CloudTranslateBackend {

    override suspend fun translateBatch(
        client: HttpClient,
        texts: List<String>,
        sourceLang: String,
        targetLang: String
    ): List<String> {
        val response = client.post("https://translation.googleapis.com/language/translate/v2") {
            parameter("key", apiKey)
            contentType(ContentType.Application.Json)
            setBody(
                GoogleTranslateRequest(
                    q = texts,
                    source = sourceLang.lowercase(),
                    target = targetLang.lowercase()
                )
            )
        }
        if (!response.status.isSuccess()) {
            throw CloudApiException(response.status.value, "Google Cloud HTTP ${response.status.value}")
        }
        return response.body<GoogleTranslateResponse>().data.translations.map { it.translatedText }
    }
}

class CloudApiException(val statusCode: Int, message: String) : Exception(message)

class CloudTranslationProvider(
    private val backend: CloudTranslateBackend,
    private val fallbackProvider: TranslationProvider = MlKitTranslationProvider(),
    private val rateLimiter: CoroutineRateLimiter = CoroutineRateLimiter(),
    private val circuitBreakerCooldownMs: Long = 30_000L
) : TranslationProvider {

    private val httpClient = HttpClient(OkHttp) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; encodeDefaults = true })
        }
        install(HttpTimeout) {
            requestTimeoutMillis = 4_000L
            connectTimeoutMillis = 2_500L
            socketTimeoutMillis = 4_000L
        }
    }

    private val circuitOpenUntilMs = AtomicLong(0L)

    override suspend fun prepare(
        sourceLang: String,
        targetLang: String,
        onDownloadStateChanged: (Boolean) -> Unit
    ): Boolean {
        runCatching { fallbackProvider.prepare(sourceLang, targetLang, onDownloadStateChanged) }
        return true
    }

    override suspend fun translateBatch(
        texts: List<String>,
        sourceLang: String,
        targetLang: String,
        onDownloadStateChanged: (Boolean) -> Unit
    ): Map<String, String> = withContext(Dispatchers.IO) {
        if (texts.isEmpty()) return@withContext emptyMap()

        if (System.currentTimeMillis() < circuitOpenUntilMs.get()) {
            return@withContext fallbackProvider.translateBatch(
                texts, sourceLang, targetLang, onDownloadStateChanged
            )
        }

        try {
            val results = LinkedHashMap<String, String>(texts.size)
            for (chunk in texts.chunked(50)) {
                rateLimiter.acquire()
                val translatedChunk = backend.translateBatch(httpClient, chunk, sourceLang, targetLang)
                chunk.zip(translatedChunk).forEach { (original, translated) ->
                    results[original] = translated
                }
            }
            results
        } catch (e: CloudApiException) {
            if (e.statusCode == 429 || e.statusCode == 456 || e.statusCode >= 500) {
                circuitOpenUntilMs.set(System.currentTimeMillis() + circuitBreakerCooldownMs)
            }
            fallbackProvider.translateBatch(texts, sourceLang, targetLang, onDownloadStateChanged)
        } catch (_: Exception) {
            fallbackProvider.translateBatch(texts, sourceLang, targetLang, onDownloadStateChanged)
        }
    }

    override fun close() {
        httpClient.close()
        fallbackProvider.close()
    }
}
