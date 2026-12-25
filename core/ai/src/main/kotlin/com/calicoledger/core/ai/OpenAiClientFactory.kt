package com.calicoledger.core.ai

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

sealed interface AiConnectionTestResult {
    data class Success(
        val models: List<String>,
        val latencyMs: Long,
    ) : AiConnectionTestResult

    data class Failure(
        val message: String,
    ) : AiConnectionTestResult
}

class OpenAiClientFactory(
    private val json: Json = DefaultAiJson,
    private val enableLogging: Boolean = false,
    private val logger: ((String) -> Unit)? = null,
) {
    private val apiCache = ConcurrentHashMap<CacheKey, OpenAiChatApi>()

    fun createApi(
        config: AiEndpointConfig,
        apiKey: String?,
        timeoutMs: Long,
    ): OpenAiChatApi? {
        val normalizedBaseUrl = normalizeOpenAiBaseUrl(config.baseUrl) ?: return null
        val cleanKey = apiKey?.trim()?.takeIf { it.isNotEmpty() }
        if (!isLocalEndpoint(normalizedBaseUrl) && cleanKey == null) {
            return null
        }

        val keyHash = cleanKey?.let(::sha256Hex).orEmpty()
        val cacheKey = CacheKey(
            baseUrl = normalizedBaseUrl,
            apiKeyHash = keyHash,
            timeoutMs = timeoutMs,
        )

        return apiCache.getOrPut(cacheKey) {
            val clientBuilder = OkHttpClient.Builder()
                .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .addInterceptor(authInterceptor(cleanKey))

            if (enableLogging) {
                val logInterceptor = if (logger != null) {
                    HttpLoggingInterceptor { message -> logger.invoke(message) }
                } else {
                    HttpLoggingInterceptor()
                }
                logInterceptor.level = HttpLoggingInterceptor.Level.BASIC
                // Always redact Authorization & Cookie headers so API keys never reach logs.
                logInterceptor.redactHeader("Authorization")
                logInterceptor.redactHeader("Cookie")
                clientBuilder.addInterceptor(logInterceptor)
            }

            Retrofit.Builder()
                .baseUrl(normalizedBaseUrl)
                .client(clientBuilder.build())
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(OpenAiChatApi::class.java)
        }
    }

    suspend fun testConnection(
        config: AiEndpointConfig,
        apiKey: String?,
        clockMs: () -> Long = System::currentTimeMillis,
    ): AiConnectionTestResult {
        val normalizedBaseUrl = normalizeOpenAiBaseUrl(config.baseUrl)
            ?: return AiConnectionTestResult.Failure("无效的服务地址，请输入合法的 HTTP/HTTPS URL")
        val cleanKey = apiKey?.trim()?.takeIf { it.isNotEmpty() }
        if (!isLocalEndpoint(normalizedBaseUrl) && cleanKey == null) {
            return AiConnectionTestResult.Failure("公网 API 地址需要配置 API Key")
        }

        val api = createApi(
            config = config.copy(baseUrl = normalizedBaseUrl),
            apiKey = cleanKey,
            timeoutMs = config.captureTimeoutMs,
        ) ?: return AiConnectionTestResult.Failure("无法创建客户端，请检查地址与密钥配置")

        val startedAt = clockMs()
        return try {
            val response = api.listModels()
            val models = response.data
                .map { it.id.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
            val elapsed = (clockMs() - startedAt).coerceAtLeast(0L)
            AiConnectionTestResult.Success(models = models, latencyMs = elapsed)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            val safeMessage = error.message
                ?.let { msg -> if (cleanKey != null) msg.replace(cleanKey, "***") else msg }
                ?.takeIf { it.isNotBlank() }
                ?: error::class.simpleName
                ?: "连接失败"
            AiConnectionTestResult.Failure(safeMessage)
        }
    }

    private fun authInterceptor(cleanKey: String?): Interceptor = Interceptor { chain ->
        val original = chain.request()
        val request = if (cleanKey != null) {
            original.newBuilder()
                .header("Authorization", "Bearer $cleanKey")
                .build()
        } else {
            original.newBuilder()
                .removeHeader("Authorization")
                .build()
        }
        chain.proceed(request)
    }

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private data class CacheKey(
        val baseUrl: String,
        val apiKeyHash: String,
        val timeoutMs: Long,
    )

    companion object {
        val DefaultAiJson: Json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }
    }
}
