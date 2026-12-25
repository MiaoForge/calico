package com.calicoledger.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiBaseUrlTest {

    @Test
    fun normalizesLocalAndCloudUrlsWithoutDuplicateV1() {
        assertEquals("http://127.0.0.1:8184/v1/", normalizeOpenAiBaseUrl("http://127.0.0.1:8184"))
        assertEquals("http://127.0.0.1:8184/v1/", normalizeOpenAiBaseUrl("http://127.0.0.1:8184/"))
        assertEquals("http://127.0.0.1:8184/v1/", normalizeOpenAiBaseUrl("http://127.0.0.1:8184/v1"))
        assertEquals("http://127.0.0.1:8184/v1/", normalizeOpenAiBaseUrl("http://127.0.0.1:8184/v1/"))
        assertEquals("http://127.0.0.1:8184/v1/", normalizeOpenAiBaseUrl("http://127.0.0.1:8184/v1/v1/"))
        assertEquals(
            "http://10.0.2.2:8184/v1/",
            normalizeOpenAiBaseUrl("http://10.0.2.2:8184/v1/chat/completions"),
        )
        assertEquals("https://api.openai.com/v1/", normalizeOpenAiBaseUrl("https://api.openai.com/v1/"))
        assertEquals("https://api.openai.com/v1/", normalizeOpenAiBaseUrl("https://api.openai.com"))
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/v1/",
            normalizeOpenAiBaseUrl("https://generativelanguage.googleapis.com/v1beta/openai"),
        )
        assertNull(normalizeOpenAiBaseUrl(""))
        assertNull(normalizeOpenAiBaseUrl("not-a-url"))
        assertNull(normalizeOpenAiBaseUrl("ftp://example.com"))
    }

    @Test
    fun distinguishesLocalAndPublicEndpointsForKeylessMode() {
        assertTrue(isLocalEndpoint("http://127.0.0.1:8184"))
        assertTrue(isLocalEndpoint("http://localhost:11434/v1"))
        assertTrue(isLocalEndpoint("http://10.0.2.2:8184"))
        assertFalse(isLocalEndpoint("https://api.openai.com/v1"))
        assertFalse(isLocalEndpoint("https://api.deepseek.com"))

        val localConfig = AiEndpointConfig(
            baseUrl = "http://127.0.0.1:8184",
            model = "qwen4-35b-a3b-gsq-rco-iq3_xxs",
            enabled = true,
        )
        assertTrue(localConfig.canCallRemote(apiKey = null))
        assertTrue(localConfig.canCallRemote(apiKey = ""))

        val cloudConfig = AiEndpointConfig(
            baseUrl = "https://api.openai.com/v1",
            model = "gpt-4o-mini",
            enabled = true,
        )
        assertFalse(cloudConfig.canCallRemote(apiKey = null))
        assertFalse(cloudConfig.canCallRemote(apiKey = "   "))
        assertTrue(cloudConfig.canCallRemote(apiKey = "sk-test-123"))

        assertFalse(localConfig.copy(enabled = false).canCallRemote(apiKey = null))
        assertFalse(localConfig.copy(model = "").canCallRemote(apiKey = null))
    }
}
