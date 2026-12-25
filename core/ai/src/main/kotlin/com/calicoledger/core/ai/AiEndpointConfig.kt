package com.calicoledger.core.ai

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.Inet4Address
import java.net.InetAddress
import java.util.Locale

@Serializable
data class AiEndpointConfig(
    val baseUrl: String = DEFAULT_LOCAL_BASE_URL,
    val model: String = "",
    val enabled: Boolean = false,
    val captureTimeoutMs: Long = DEFAULT_CAPTURE_TIMEOUT_MS,
    val insightTimeoutMs: Long = DEFAULT_INSIGHT_TIMEOUT_MS,
) {
    fun normalizedBaseUrlOrNull(): String? = normalizeOpenAiBaseUrl(baseUrl)

    fun isLocal(): Boolean = isLocalEndpoint(baseUrl)

    fun canCallRemote(apiKey: String?): Boolean =
        enabled &&
            model.isNotBlank() &&
            normalizedBaseUrlOrNull() != null &&
            (isLocal() || !apiKey.isNullOrBlank())

    companion object {
        const val DEFAULT_LOCAL_BASE_URL: String = "http://127.0.0.1:8184"
        const val DEFAULT_CAPTURE_TIMEOUT_MS: Long = 12_000L
        const val DEFAULT_INSIGHT_TIMEOUT_MS: Long = 30_000L
    }
}

interface AiConfigProvider {
    suspend fun getConfig(): AiEndpointConfig
}

interface AiCredentialProvider {
    suspend fun getApiKey(): String?
}

fun normalizeOpenAiBaseUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return null
    val parsed = trimmed.toHttpUrlOrNull() ?: return null
    if (parsed.scheme != "http" && parsed.scheme != "https") return null

    var normalizedPath = parsed.encodedPath
        .replace(Regex("/+"), "/")
        .trimEnd('/')

    // Strip known endpoint suffixes when a user pastes a full URL.
    normalizedPath = normalizedPath
        .removeSuffix("/chat/completions")
        .removeSuffix("/models")
        .trimEnd('/')

    // Collapse accidental duplicate /v1 segments (e.g. /v1/v1).
    while (normalizedPath.endsWith("/v1/v1", ignoreCase = true)) {
        normalizedPath = normalizedPath.dropLast(3)
    }

    val finalPath = when {
        normalizedPath.isEmpty() -> "/v1/"
        normalizedPath.equals("/v1", ignoreCase = true) -> "/v1/"
        normalizedPath.endsWith("/v1", ignoreCase = true) -> "$normalizedPath/"
        else -> "$normalizedPath/v1/"
    }

    return parsed.newBuilder()
        .encodedPath(finalPath)
        .query(null)
        .fragment(null)
        .build()
        .toString()
}

fun isLocalEndpoint(rawUrl: String): Boolean {
    val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return false
    val host = parsed.host.trim('[', ']').lowercase(Locale.ROOT)
    if (host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2" || host == "::1") {
        return true
    }
    return runCatching {
        val address = InetAddress.getByName(host)
        if (address.isLoopbackAddress) {
            true
        } else if (address is Inet4Address) {
            val bytes = address.address
            val first = bytes[0].toInt() and 0xFF
            val second = bytes[1].toInt() and 0xFF
            first == 10 ||
                (first == 192 && second == 168) ||
                (first == 172 && second in 16..31)
        } else {
            false
        }
    }.getOrDefault(false)
}
