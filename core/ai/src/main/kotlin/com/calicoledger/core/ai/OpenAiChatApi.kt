package com.calicoledger.core.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

@Serializable
data class ChatMessage(
    val role: String,
    val content: String,
)

@Serializable
data class ResponseFormat(
    val type: String,
)

@Serializable
data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val temperature: Double = 0.1,
    @SerialName("response_format")
    val responseFormat: ResponseFormat? = null,
)

@Serializable
data class ChatCompletionChoice(
    val index: Int = 0,
    val message: ChatMessage,
)

@Serializable
data class ChatCompletionResponse(
    val id: String? = null,
    val choices: List<ChatCompletionChoice> = emptyList(),
)

@Serializable
data class OpenAiModelEntry(
    val id: String,
)

@Serializable
data class OpenAiModelsResponse(
    val data: List<OpenAiModelEntry> = emptyList(),
)

interface OpenAiChatApi {
    @POST("chat/completions")
    suspend fun createChatCompletion(
        @Body request: ChatCompletionRequest,
    ): ChatCompletionResponse

    @GET("models")
    suspend fun listModels(): OpenAiModelsResponse
}
