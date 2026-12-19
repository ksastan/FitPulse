package com.fitpulse.app.ai

import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

internal data class Message(val role: String, val content: String)
internal data class ChatRequest(
    val messages: List<Message>,
    val model: String = "@cf/openai/gpt-oss-120b",
    val max_tokens: Int = 8192,
    val stream: Boolean = false
)
internal data class Choice(val message: Message?, val finish_reason: String?)
internal data class Completion(val choices: List<Choice>?)

internal interface WorkersService {
    @POST("client/v4/accounts/{account}/ai/v1/chat/completions")
    suspend fun complete(
        @Path("account") account: String,
        @Header("Authorization") bearer: String,
        @Body request: ChatRequest
    ): Completion
}

class AnalysisFailure(val explanation: String) : Exception(explanation)

internal object WorkersAi {
    fun validAccount(value: String) = value.matches(Regex("[0-9a-fA-F]{32}"))
    fun validToken(value: String) = value.length in 20..512 && value.all { it.code in 33..126 }

    internal fun client() = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(240, TimeUnit.SECONDS)
        .callTimeout(260, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)

    internal fun service(http: OkHttpClient): WorkersService = Retrofit.Builder()
        .baseUrl("https://api.cloudflare.com/")
        .client(http)
        .addConverterFactory(GsonConverterFactory.create())
        .build().create(WorkersService::class.java)

    private val api by lazy { service(client().build()) }

    suspend fun request(account: String, token: String, prompt: String, endpoint: WorkersService = api): String {
        if (!validAccount(account) || !validToken(token)) throw AnalysisFailure("Проверь Account ID и токен Workers AI.")
        if (prompt.isBlank() || prompt.toByteArray().size > MAX_PROMPT_BYTES)
            throw AnalysisFailure("Подготовь запрос заново или выбери более короткий период.")
        val answer = endpoint.complete(account, "Bearer $token", ChatRequest(listOf(Message("user", prompt))))
        val first = answer.choices?.firstOrNull()
        if (first?.finish_reason == "length") throw AnalysisFailure(
            "Ответ обрезан моделью. Сократи период или используй ручной режим. План сохранён без изменений.")
        return first?.message?.content?.trim()?.takeIf { it.isNotBlank() }
            ?: throw AnalysisFailure("Модель не вернула текст. Можно скопировать запрос в другой чат.")
    }

    // Do not surface raw network messages, response bodies, headers or credentials.
    fun explain(error: Exception): String = when (error) {
        is AnalysisFailure -> error.explanation
        is HttpException -> when (error.code()) {
            401, 403, 404 -> "Проверь Account ID и право токена на запуск Workers AI."
            402, 429 -> "Достигнут лимит Cloudflare. Проверь бесплатную квоту или скопируй запрос в чат."
            400, 413, 422 -> "Сервис отклонил запрос. Проверь настройки и попробуй более короткий период."
            else -> "Workers AI недоступен (HTTP ${error.code()}). Повтори позже или скопируй запрос."
        }
        is SocketTimeoutException -> "Время ожидания истекло. Запрос мог учесться в квоте. Автоповтора нет."
        is IOException -> "Не удалось получить ответ Workers AI. Проверь соединение или скопируй запрос."
        else -> "Не удалось обработать ответ. Можно использовать ручной режим."
    }
}
