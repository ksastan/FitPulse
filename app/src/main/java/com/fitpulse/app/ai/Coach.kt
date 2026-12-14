package com.fitpulse.app.ai

import com.fitpulse.app.*
import com.fitpulse.app.data.*
import com.google.gson.*

data class Advice(val analysis: String, val exercises: List<ExerciseEntity>)

object Coach {
    const val format = """
Ответь одним JSON без Markdown. В analysis дай рекомендации на русском по объёму, повторам, восстановлению, пульсу в подходах и теннису. Не выдумывай пропущенные измерения и веса. Не ставь диагнозы. Ноль кг означает отсутствие дополнительного веса.
{"analysis":"Выводы и рекомендации","correctedProgram":null}
Если нужны изменения, вместо null дай объект {"days":[{"name":"Пн","exercises":[{"name":"Жим штанги лёжа","muscle":"Грудь","equipment":"BARBELL","target":"3 × 6–8","superset":"","restSec":150,"note":""}]},{"name":"Пт","exercises":[{"name":"Тяга верхнего блока","muscle":"Спина","equipment":"CABLE","target":"3 × 8–12","superset":"","restSec":120,"note":""}]}]} с ДВУМЯ полными силовыми днями в порядке Пн, Пт. Имена дней строго «Пн» и «Пт». Это ключи шаблонов. Фактические дни указаны в расписании. Теннис остаётся по плану. В день 1–6 упражнений, 1–5 подходов, 1–30 повторений. Формат target строго как в примере. Для суперсета укажи взаимно точные имена двух соседних упражнений в superset. Отдых 30–300 секунд. Группы: Грудь, Спина, Плечи, Руки, Ноги, Пресс. equipment: BARBELL, DUMBBELL, CABLE, MACHINE, BODYWEIGHT.
"""
    private fun JsonObject.string(key: String, max: Int = 80): String {
        val v = get(key)
        require(v != null && v.isJsonPrimitive && v.asJsonPrimitive.isString)
        return v.asString.trim().also { require(it.length <= max) }
    }

    fun parse(input: String): Advice {
        require(input.length <= 48000)
        val root = JsonParser.parseString(input.trim().removePrefix("```json").removeSuffix("```").trim()).asJsonObject
        val analysis = root.string("analysis", 8000)
        require(analysis.isNotBlank() && root.has("correctedProgram"))
        if (root["correctedProgram"].isJsonNull) return Advice(analysis, emptyList())
        val days = root["correctedProgram"].asJsonObject["days"].asJsonArray
        require(days.size() == 2)
        val rows = days.flatMapIndexed { d, day ->
            require(day.asJsonObject.string("name") == if (d == 0) "Пн" else "Пт")
            val list = day.asJsonObject["exercises"].asJsonArray.map { it.asJsonObject }
            require(list.size in 1..6)
            val names = list.map { it.string("name") }
            require(names.none { it.isBlank() } && names.distinctBy { it.lowercase() }.size == names.size)
            list.mapIndexed { i, e ->
                val muscle = e.string("muscle")
                val code = e.string("equipment")
                require(muscle in MUSCLE_GROUPS && code in EQUIPMENT_CODES)
                val target = Regex("""([1-5])\s*[xх×]\s*(\d{1,2})\s*[-–—]\s*(\d{1,2})""").matchEntire(e.string("target"))
                    ?: error("target")
                val (sets, low, high) = target.destructured
                require(low.toInt() in 1..high.toInt() && high.toInt() <= 30)
                val pair = e.string("superset")
                val j = names.indexOf(pair)
                if (pair.isNotEmpty()) require(j >= 0 && kotlin.math.abs(i-j) == 1 && list[j].string("superset") == names[i])
                val rest = e["restSec"].asJsonPrimitive
                require(rest.isNumber && rest.asString.toInt() in 30..300)
                val id = (d * 10 + i + 1).toLong()
                ExerciseEntity(id, if (d == 0) 1 else 5, names[i], muscle, code,
                    sets.toInt(), low.toInt(), high.toInt(), defaultStepKg(code), i, e.string("note", 500),
                    partnerId = if (j > i) id + 1 else null, restSec = rest.asInt)
            }
        }
        return Advice(analysis, rows)
    }
}
