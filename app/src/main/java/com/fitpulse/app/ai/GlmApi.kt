package com.fitpulse.app.ai

import com.google.gson.GsonBuilder
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.POST
import java.util.concurrent.TimeUnit

data class ChatMessage(val role: String, val content: String)

data class ChatRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val temperature: Double? = 0.5
)

data class ChatChoice(val index: Int? = null, val message: ChatMessage? = null)

data class ChatResponse(
    val id: String? = null,
    val model: String? = null,
    val choices: List<ChatChoice> = emptyList()
)

interface GlmService {
    @POST("chat/completions")
    suspend fun chatCompletions(@Body request: ChatRequest): ChatResponse
}

/** Клиент OpenAI-совместимого API (по умолчанию — z.ai, модель GLM). */
object GlmApi {

    fun create(baseUrl: String, apiKey: String): GlmService {
        var url = baseUrl.trim()
        if (url.endsWith("chat/completions")) url = url.removeSuffix("chat/completions")
        if (!url.endsWith("/")) url += "/"

        val http = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS) // большие ответы модели
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("Authorization", "Bearer $apiKey")
                        .header("Content-Type", "application/json")
                        .build()
                )
            }
            .build()

        val gson = GsonBuilder().setLenient().create()
        return Retrofit.Builder()
            .baseUrl(url)
            .client(http)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(GlmService::class.java)
    }
}
