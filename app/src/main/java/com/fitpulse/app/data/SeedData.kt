package com.fitpulse.app.data

/**
 * Стартовый план: приоритет груди — Пн и Пт,
 * каждая силовая укладывается в 40 минут; Вт — теннис 60 минут; остальные дни — отдых.
 * У каждого упражнения 3 альтернативы на ту же мышечную группу — на случай занятого тренажёра.
 */
object SeedData {

    /** Заполняет базу планом при первом запуске. */
    suspend fun seedIfEmpty(dao: ExerciseDao) {
        if (dao.allDays().isNotEmpty()) return

        listOf(
            PlanDayEntity(1, "GYM", "Верх тела · А", 40),
            PlanDayEntity(2, "TENNIS", "Теннис", 60),
            PlanDayEntity(3, "REST", "Отдых", 0),
            PlanDayEntity(4, "REST", "Отдых", 0),
            PlanDayEntity(5, "GYM", "Спина, грудь и ноги · Б", 40),
            PlanDayEntity(6, "REST", "Отдых / лёгкая активность", 0),
            PlanDayEntity(7, "REST", "Отдых", 0)
        ).forEach { dao.insertDay(it) }

        Training.install(dao)
    }
}
