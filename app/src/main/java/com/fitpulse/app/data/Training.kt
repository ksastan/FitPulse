package com.fitpulse.app.data

import java.time.Instant

fun SetLogEntity.withPulse(points: List<Pair<Instant, Int>>): SetLogEntity {
    val start = beganAt ?: return this
    val values = points.filter { it.first.toEpochMilli() in start until timestamp }.map { it.second }
    if (values.isEmpty() || values.size < (samples ?: 0)) return this
    return copy(avgHr = values.average().toInt(), maxHr = values.max(), samples = values.size)
}

// Ссылка направлена от первого упражнения пары ко второму.
fun nextInPair(firstCount: Int, secondCount: Int, secondTarget: Int) =
    secondCount < firstCount && secondCount < secondTarget

object Training {
    val catalog = mapOf(
        "Грудь" to listOf("Жим штанги лёжа", "Брусья с наклоном корпуса", "Бабочка (pec deck)", "Жим гантелей лёжа", "Сведение рук в кроссовере", "Отжимания от пола"),
        "Спина" to listOf("Подтягивания на турнике", "Тяга нижнего блока", "Тяга верхнего блока", "Тяга штанги к груди в наклоне", "Тяга гантели в наклоне", "Подтягивания в гравитроне"),
        "Плечи" to listOf("Жим гантелей сидя", "Жим штанги стоя", "Отведение рук в тренажёре", "Подъём гантелей в стороны", "Отведение руки на нижнем блоке", "Разведение гантелей в наклоне", "Обратная бабочка в тренажёре"),
        "Руки" to listOf("Сгибание рук со штангой", "Молот с гантелями", "Сгибание рук в тренажёре", "Сгибание рук на блоке"),
        "Ноги" to listOf("Жим ногами", "Присед со штангой", "Выпады с гантелями", "Приседания", "Сгибание ног сидя в тренажёре", "Сгибание ног лёжа в тренажёре", "Сгибание ноги на нижнем блоке", "Сгибание ног с фитболом"),
        "Пресс" to listOf("Скручивания", "Подъём коленей в висе", "Скручивания на блоке", "Обратные скручивания")
    )

    private fun equipment(name: String) = when {
        "штанг" in name -> "BARBELL"
        "гантел" in name -> "DUMBBELL"
        "блок" in name || "кроссовер" in name -> "CABLE"
        "тренаж" in name || "гравитрон" in name || "Бабочка" in name || name == "Жим ногами" -> "MACHINE"
        else -> "BODYWEIGHT"
    }

    private fun similar(e: ExerciseEntity): List<String> {
        val names = catalog[e.muscleGroup].orEmpty()
        return when {
            e.muscleGroup == "Ноги" && e.name.startsWith("Сгибание") -> names.drop(4)
            e.muscleGroup == "Плечи" && e.name in names.drop(2) -> names.drop(2)
            else -> names
        }
    }

    fun alternatives(e: ExerciseEntity): List<ExerciseAlternativeEntity> =
        similar(e).filterNot { it.equals(e.name, true) }.take(3).map {
            val code = equipment(it)
            ExerciseAlternativeEntity(exerciseId = e.id, name = it, equipment = code,
                progressionStepKg = com.fitpulse.app.defaultStepKg(code))
        }

    fun exercise(day: Long, group: String, index: Int, sets: Int, low: Int, high: Int): ExerciseEntity {
        val name = catalog.getValue(group)[index]
        val code = equipment(name)
        return ExerciseEntity(dayId = day, name = name, muscleGroup = group, equipment = code,
            setsTarget = sets, repsMin = low, repsMax = high, progressionStepKg = com.fitpulse.app.defaultStepKg(code))
    }

    fun additions(day: Long, group: String) = when (group) {
        "Плечи" -> listOf(exercise(day, group, 3, 2, 12, 15).copy(progressionStepKg = 1.0, restSec = 60))
        "Ноги" -> listOf(exercise(day, group, 0, 2, 10, 12).copy(restSec = 90),
            exercise(day, group, 4, 2, 10, 15).copy(restSec = 75))
        else -> emptyList()
    }

    val week = listOf(
        exercise(1, "Грудь", 0, 3, 6, 8),
        exercise(1, "Спина", 0, 3, 5, 8),
        exercise(1, "Грудь", 2, 2, 10, 15),
        exercise(1, "Спина", 1, 2, 10, 12),
    ) + additions(1, "Плечи") + listOf(
        exercise(5, "Спина", 3, 3, 8, 10),
        exercise(5, "Грудь", 1, 3, 6, 10),
        exercise(5, "Спина", 2, 3, 8, 12)
    ) + additions(5, "Ноги")

    suspend fun install(dao: ExerciseDao) {
        week.groupBy { it.dayId }.forEach { (day, rows) ->
            val inserted = rows.mapIndexed { i, row ->
                val e = row.copy(id = dao.insertExercise(row.copy(orderIndex = i)), orderIndex = i)
                alternatives(e).forEach { dao.insertAlternative(it) }
                e
            }
            if (day == 1L) dao.updateExercise(inserted[2].copy(partnerId = inserted[3].id))
        }
    }
}
