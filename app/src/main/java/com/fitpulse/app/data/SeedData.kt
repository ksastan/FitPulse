package com.fitpulse.app.data

/**
 * Стартовый план: приоритет груди — Пн (Грудь A) и Чт (Грудь B), интервал 72 часа,
 * каждая силовая укладывается в 40 минут; Вт — теннис 60 минут; остальные дни — отдых.
 * У каждого упражнения 3 альтернативы на ту же мышечную группу — на случай занятого тренажёра.
 */
object SeedData {

    data class Alt(val name: String, val equipment: String, val stepKg: Double)

    data class Ex(
        val name: String,
        val equipment: String,
        val sets: Int,
        val repsMin: Int,
        val repsMax: Int,
        val stepKg: Double,
        val notes: String,
        val alternatives: List<Alt>
    )

    val monday: List<Ex> = listOf(
        Ex(
            "Жим штанги лёжа", "BARBELL", 4, 6, 8, 2.5,
            "Главное упражнение дня. Отдых между подходами — до пульса ниже 120.",
            listOf(
                Alt("Жим гантелей лёжа", "DUMBBELL", 2.0),
                Alt("Жим в тренажёре Смита", "MACHINE", 2.5),
                Alt("Жим в хаммер-тренажёре", "MACHINE", 2.5)
            )
        ),
        Ex(
            "Жим гантелей на наклонной скамье", "DUMBBELL", 3, 8, 10, 2.0,
            "Наклон 30° — акцент на верхнюю часть груди.",
            listOf(
                Alt("Жим штанги на наклонной скамье", "BARBELL", 2.5),
                Alt("Жим в наклонном хаммер-тренажёре", "MACHINE", 2.5),
                Alt("Жим гантелей лёжа", "DUMBBELL", 2.0)
            )
        ),
        Ex(
            "Сведение рук в кроссовере", "CABLE", 3, 10, 12, 2.5,
            "Финишер: медленное сведéние, пауза 1–2 секунды в точке сокращения.",
            listOf(
                Alt("Бабочка (pec deck)", "MACHINE", 2.5),
                Alt("Разводка гантелей лёжа", "DUMBBELL", 1.0),
                Alt("Отжимания на брусьях", "BODYWEIGHT", 2.5)
            )
        )
    )

    val thursday: List<Ex> = listOf(
        Ex(
            "Жим штанги на наклонной скамье", "BARBELL", 4, 6, 8, 2.5,
            "Акцент дня — верх груди. Наклон 30°.",
            listOf(
                Alt("Жим гантелей на наклонной скамье", "DUMBBELL", 2.0),
                Alt("Жим в тренажёре Смита на наклонной", "MACHINE", 2.5),
                Alt("Жим в наклонном хаммер-тренажёре", "MACHINE", 2.5)
            )
        ),
        Ex(
            "Жим гантелей лёжа", "DUMBBELL", 3, 8, 10, 2.0,
            "База на среднюю часть груди.",
            listOf(
                Alt("Жим штанги лёжа", "BARBELL", 2.5),
                Alt("Жим лёжа в хаммер-тренажёре", "MACHINE", 2.5),
                Alt("Отжимания на брусьях", "BODYWEIGHT", 2.5)
            )
        ),
        Ex(
            "Бабочка (pec deck)", "MACHINE", 3, 12, 15, 2.5,
            "Изоляция, высокоповторный финишер.",
            listOf(
                Alt("Сведение рук в кроссовере", "CABLE", 2.5),
                Alt("Разводка гантелей на наклонной", "DUMBBELL", 1.0),
                Alt("Отжимания от пола", "BODYWEIGHT", 2.5)
            )
        )
    )

    /** Заполняет базу планом при первом запуске. */
    suspend fun seedIfEmpty(dao: ExerciseDao) {
        if (dao.count() > 0) return

        listOf(
            PlanDayEntity(1, "GYM", "Грудь A — силовая", 40),
            PlanDayEntity(2, "TENNIS", "Теннис", 60),
            PlanDayEntity(3, "REST", "Отдых", 0),
            PlanDayEntity(4, "GYM", "Грудь B — силовая", 40),
            PlanDayEntity(5, "REST", "Отдых", 0),
            PlanDayEntity(6, "REST", "Отдых / лёгкая активность", 0),
            PlanDayEntity(7, "REST", "Отдых", 0)
        ).forEach { dao.insertDay(it) }

        suspend fun insertDay(dayId: Long, list: List<Ex>) {
            list.forEachIndexed { i, ex ->
                val id = dao.insertExercise(
                    ExerciseEntity(
                        dayId = dayId,
                        name = ex.name,
                        muscleGroup = "Грудь",
                        equipment = ex.equipment,
                        setsTarget = ex.sets,
                        repsMin = ex.repsMin,
                        repsMax = ex.repsMax,
                        progressionStepKg = ex.stepKg,
                        orderIndex = i,
                        notes = ex.notes
                    )
                )
                ex.alternatives.forEach {
                    dao.insertAlternative(
                        ExerciseAlternativeEntity(
                            exerciseId = id,
                            name = it.name,
                            equipment = it.equipment,
                            progressionStepKg = it.stepKg
                        )
                    )
                }
            }
        }
        insertDay(1, monday)
        insertDay(4, thursday)
    }
}
