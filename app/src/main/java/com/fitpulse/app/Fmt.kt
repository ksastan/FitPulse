package com.fitpulse.app

import java.time.LocalDate
import java.util.Locale

/** Мелкие помощники форматирования, общие для всего приложения. */
object Fmt {

    /** 60 -> "60", 62.5 -> "62,5" */
    fun kg(v: Double): String =
        if (v % 1.0 == 0.0) v.toInt().toString()
        else String.format(Locale.US, "%.1f", v)

    /** Разбор ввода веса: допускает запятую и точку. */
    fun parseKg(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()

    /** Секунды -> "2:34". */
    fun min(totalSeconds: Int): String =
        String.format(Locale.US, "%d:%02d", totalSeconds / 60, totalSeconds % 60)

    /** Минуты сна -> "7 ч 12 мин". */
    fun sleep(minutes: Long): String = "${minutes / 60} ч ${minutes % 60} мин"

    /** ISO-день недели (1 = Пн) -> "Пн". */
    fun dow(isoDay: Long): String = when (isoDay.toInt()) {
        1 -> "Пн"; 2 -> "Вт"; 3 -> "Ср"; 4 -> "Чт"; 5 -> "Пт"; 6 -> "Сб"; 7 -> "Вс"; else -> "?"
    }

    fun dowShort(date: LocalDate): String = dow(date.dayOfWeek.value.toLong())

    /** Дата -> "05.12". */
    fun dateShort(date: LocalDate): String =
        String.format(Locale.US, "%02d.%02d", date.dayOfMonth, date.monthValue)

    fun equipmentLabel(code: String): String = when (code) {
        "BARBELL" -> "Штанга"
        "DUMBBELL" -> "Гантели"
        "CABLE" -> "Кроссовер"
        "MACHINE" -> "Тренажёр"
        "BODYWEIGHT" -> "Свой вес"
        else -> code
    }
}

val EQUIPMENT_CODES = listOf("BARBELL", "DUMBBELL", "CABLE", "MACHINE", "BODYWEIGHT")
val MUSCLE_GROUPS = listOf("Грудь", "Спина", "Плечи", "Руки", "Ноги", "Пресс")

/** Шаг двойной прогрессии по умолчанию: штанга +2,5 кг, гантели +2 кг. */
fun defaultStepKg(equipment: String): Double = when (equipment) {
    "BARBELL" -> 2.5
    "DUMBBELL" -> 2.0
    else -> 2.5
}
