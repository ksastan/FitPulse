package com.fitpulse.app

import com.fitpulse.app.ai.*
import com.fitpulse.app.data.*
import com.fitpulse.app.health.PulseProfile
import com.fitpulse.app.health.Recovery
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ReviewTest {
    private val format = Coach.formatFor(listOf("Пн", "Пт"))
    private val session = WorkoutSessionEntity(1, 1, "2026-03-23", 100, 1000, 40,
        sport = "GYM", gameNote = "Не отправлять", avgHr = 125, maxHr = 150,
        pulseSummary = PulseProfile(recovery = Recovery(150, 110, null)).encode(), exportKey = "private-id", effort = 6)
    private val log = SetLogEntity(1, 1, "Жим", 1, 8, 62.5, 500, avgHr = 141, maxHr = 161)

    @Test fun optionalHealthAndPrivateFields() {
        fun build(enabled: Boolean) = weeklyReview(90, enabled, "ПЛАН", "Итоги", format,
            listOf(session, session.copy(id = 2, finishedAt = null)),
            listOf(log, log.copy(exerciseName = "Лишняя разминка", warmup = true)))
        val draft = build(false)
        assertEquals(1, draft.total)
        assertTrue(draft.text.contains("Жим #1 · 62.5 кг × 8"))
        assertTrue(draft.text.contains("sRPE 240"))
        assertTrue(draft.text.endsWith(format))
        assertFalse(draft.text.contains("141/161"))
        assertFalse(draft.text.contains("125/150"))
        assertFalse(draft.text.contains("HRR1"))
        val rich = build(true).text
        assertTrue(rich.contains("HRR1 40"))
        assertTrue(rich.contains("141/161"))
        listOf("private-id","Не отправлять","Лишняя разминка").forEach { assertFalse(rich.contains(it)) }
    }

    @Test fun hugeHistoryFitsAndPreservesNewestCompleteSessionsAndWeeklyTotals() {
        val sessions = (1L..365).map { day ->
            session.copy(id = day, startedAt = day * 1000, finishedAt = day * 1000 + 500,
                date = LocalDate.of(2025,12,31).plusDays(day).toString())
        }
        val logs = sessions.flatMap { s -> (1..25).map { i ->
            log.copy(sessionId = s.id, exerciseName = "Упражнение из занятия ${s.id}", setIndex = i)
        } }
        val review = weeklyReview(365, true, "Программа целиком", "Сводка", format, sessions, logs)
        assertEquals(365,review.total)
        assertTrue(review.detailed in 7..364)
        assertTrue(review.text.toByteArray().size <= MAX_PROMPT_BYTES)
        assertTrue(review.text.contains("Программа целиком"))
        assertTrue(review.text.contains("2025-12-29 · зал 4, рабочих подходов 100"))
        assertTrue(review.text.contains("Упражнение из занятия 365 #25"))
        assertFalse(review.text.contains("Упражнение из занятия 1 #1"))
        assertEquals(25 * review.detailed, Regex("Упражнение из занятия").findAll(review.text).count())
        assertTrue(review.text.endsWith(format))
    }

    @Test fun oversizedPlanFailsBeforeSending() {
        assertThrows(AnalysisFailure::class.java) {
            weeklyReview(30, false, "Я".repeat(MAX_PROMPT_BYTES), "", format, emptyList(), emptyList())
        }
    }

    private val id = "a".repeat(32)
    private val token = "test_" + "Z".repeat(36)
    private var counts = 0

    // No network access, no API credentials. Retrofit still serializes the real request.
    private fun service(code: Int, json: String) = WorkersAi.service(WorkersAi.client().addInterceptor { chain ->
        counts++
        val req = chain.request()
        assertEquals("https://api.cloudflare.com/client/v4/accounts/$id/ai/v1/chat/completions",req.url.toString())
        assertEquals("Bearer $token",req.header("Authorization"))
        val body = Buffer().also { req.body!!.writeTo(it) }.readUtf8()
        assertFalse(body.contains(token))
        val data = JsonParser.parseString(body).asJsonObject
        assertEquals("@cf/openai/gpt-oss-120b",data["model"].asString)
        assertEquals(8192,data["max_tokens"].asInt)
        assertEquals("Мой запрос",data["messages"].asJsonArray.single().asJsonObject["content"].asString)
        Response.Builder().request(req).code(code).protocol(Protocol.HTTP_1_1).message("mock")
            .body(json.toResponseBody("application/json".toMediaType())).build()
    }.build())

    @Test fun oneCallRoundTripToVerifiedAdvice() = runBlocking {
        val text = """{"analysis":"Оставить вес","correctedProgram":null}"""
        val response = Completion(listOf(Choice(Message("assistant",text),"stop")))
        val answer = WorkersAi.request(id,token,"Мой запрос",service(200,Gson().toJson(response)))
        assertEquals("Оставить вес",Coach.parse(answer).analysis)
        assertEquals(1,counts)
    }

    @Test fun failureNeverShowsSensitiveBodyOrRetries() = runBlocking {
        for (code in listOf(401, 403, 413, 429, 503)) {
            val failure = runCatching { WorkersAi.request(id,token,"Мой запрос",service(code,token)) }.exceptionOrNull()
            val message = WorkersAi.explain(failure as Exception)
            assertFalse(message.contains(token))
            if (code == 429) assertTrue(message.contains("лимит"))
        }
        assertEquals(5,counts)
    }

    @Test fun invalidSettingsAndOversizedDataCannotLeaveDevice() = runBlocking {
        val mock = service(200,"{}")
        for (account in listOf("", "https://api.z.ai/", "../" + id, "g".repeat(32))) {
            assertTrue(runCatching { WorkersAi.request(account,token,"Мой запрос",mock) }.isFailure)
        }
        assertTrue(runCatching { WorkersAi.request(id,"","Мой запрос",mock) }.isFailure)
        assertTrue(runCatching { WorkersAi.request(id,token,"Ы".repeat(60000),mock) }.isFailure)
        assertEquals(0,counts)
        assertFalse(WorkersAi.client().build().followRedirects)
    }

    @Test fun emptyOrTruncatedResponsesNotAccepted() = runBlocking {
        for (json in listOf("{}", """{"choices":[{"message":{"content":"  "}}]}""",
            """{"choices":[{"finish_reason":"length","message":{"content":"partial"}}]}""")) {
            assertTrue(runCatching { WorkersAi.request(id,token,"Мой запрос",service(200,json)) }
                .exceptionOrNull() is AnalysisFailure)
        }
    }
}
