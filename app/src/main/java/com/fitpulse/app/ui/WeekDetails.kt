package com.fitpulse.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitpulse.app.Fmt
import com.fitpulse.app.health.*
import com.fitpulse.app.vm.AppViewModel
import java.time.ZoneId

@Composable
internal fun AerobicGauge(report: WeeklyActivity) {
    val color = if (report.remaining == 0L) DayColors.rest else DayColors.cardio
    val known = report.cardio.any { it.intensity != null }
    Text(if (known) "${report.minutes} / $WHO_MINUTES мин" else "— / $WHO_MINUTES мин",
        fontSize = 23.sp, fontWeight = FontWeight.Bold, color = color)
    LinearProgressIndicator(progress = { (report.minutes / WHO_MINUTES.toFloat()).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).height(7.dp), color = color)
    Hint(when {
        report.cardio.isEmpty() -> "За неделю пока нет записанного кардио."
        !known -> "Уточни активные минуты или настрой расчёт по пульсу."
        report.remaining == 0L -> "Нижний ориентир достигнут."
        else -> "До 150 мин ещё ${report.remaining} мин умеренной активности."
    })
    if (known && report.incomplete) Hint("Часть времени без оценки интенсивности.")
}

private fun clock(ms: Long) = Fmt.min((ms / 1000).toInt())

@Composable
internal fun WeekDetails(vm: AppViewModel, report: WeeklyActivity, maxHr: Int?, busy: Boolean,
                         back: () -> Unit, save: (ActivityEntry, Intensity?) -> Unit) {
    var setup by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<ActivityEntry?>(null) }
    val health by vm.healthUi.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        .padding(bottom = 24.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = back) { Text("← Сегодня") }
            TextButton(onClick = vm::refreshHealth, enabled = !busy) { Text("Обновить") }
        }
        Text("Ориентиры ВОЗ", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Hint("Для взрослых · с понедельника по воскресенье")
        SectionCard("Аэробная активность") {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else {
                AerobicGauge(report)
                if (report.cardio.any { it.intensity != null }) {
                    Text("Умеренно · ${clock(report.moderate)}   Интенсивно · ${clock(report.vigorous)}", fontSize = 14.sp)
                }
            }
            Hint("150–300 мин умеренно или 75–150 мин интенсивно за неделю. Можно сочетать. Каждая интенсивная минута считается за две. Итог округлён вниз.")
        }
        SectionCard("Силовые · ${report.strengthDays.size} из 2 дней") {
            Hint("Ориентир — все основные группы мышц с умеренным или большим усилием минимум дважды в неделю. Сверь охват на карте мышц.")
            Hint("Старайся меньше сидеть. Даже короткая прогулка полезна.")
            if (report.externalStrength > 0) Hint("Из Health Connect без подробностей о подходах · ${report.externalStrength}")
        }
        Text("Как учтено кардио", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
        TextButton(onClick = { setup = true }) {
            Text(if (maxHr == null) "Указать максимальную ЧСС" else "ЧССмакс · $maxHr уд/мин   Изменить")
        }
        Hint("Оценка FitPulse по ЧССмакс · от 64% умеренно, от 77% интенсивно. Время ниже порога и пробелы более 10 с пропущены. Средняя ЧСС не заменяет замеры.")
        if (HealthMetric.EXERCISE !in health.access || health.workoutsFailed) {
            Hint("Внешние тренировки недоступны. Проверь доступ во вкладке «Часы».")
        } else if (HealthMetric.PULSE !in health.access) Hint("Нет доступа к измерениям ЧСС в Health Connect.")
        if (report.cardio.isEmpty() && !busy) Hint("Начни кардио в FitPulse или добавь занятие через Health Connect.")
        report.cardio.forEach { item ->
            val row = item.row
            val date = Fmt.dateShort(row.start.atZone(ZoneId.systemDefault()).toLocalDate())
            SectionCard("$date · ${row.label} · ${row.minutes} мин") {
                val value = item.intensity
                val source = if (row.localId == null) "Health Connect" else "FitPulse"
                Hint(when {
                    item.manual -> "$source · вручную"
                    item.measuredMs == 0L -> "$source · нет интервалов ЧСС"
                    else -> "$source · с пульсом ${clock(item.measuredMs)} из ${clock(row.durationMs)}"
                })
                if (value == null) Text("Интенсивность не определена", fontSize = 14.sp)
                else Text("Умеренно ${clock(value.moderate)} · интенсивно ${clock(value.vigorous)}", fontSize = 14.sp)
                if (item.excludedMs > 0) Hint("Учтена только непересекающаяся часть недели. Возможное совпадение или время вне недели · ${clock(item.excludedMs)}.")
                TextButton(onClick = { selected = row }) { Text("Уточнить минуты") }
            }
        }
        Hint("Засчитываются распознанные кардиотренировки. Ходьбу запиши как занятие. Шаги, силовые паузы и MET автоматически в минуты не переводятся.")
    }
    if (setup) MaxHeartDialog(maxHr, { setup = false }) {
        vm.settings.setMaxHr(it)
        setup = false
    }
    selected?.let { row ->
        IntensityDialog(row, vm.settings.intensity(row), { selected = null }) {
            save(row, it)
            selected = null
        }
    }
}

@Composable
private fun IntensityDialog(row: ActivityEntry, prior: Intensity?, close: () -> Unit, save: (Intensity?) -> Unit) {
    var moderate by remember { mutableStateOf(prior?.let { (it.moderate / MINUTE_MS).toString() }.orEmpty()) }
    var vigorous by remember { mutableStateOf(prior?.let { (it.vigorous / MINUTE_MS).toString() }.orEmpty()) }
    val a = moderate.ifBlank { "0" }.toIntOrNull()
    val b = vigorous.ifBlank { "0" }.toIntOrNull()
    val valid = a != null && b != null && (moderate.isNotEmpty() || vigorous.isNotEmpty()) &&
        a in 0..row.minutes && b in 0..(row.minutes - a)
    AlertDialog(onDismissRequest = close, title = { Text("${row.label} · ${row.minutes} мин") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Hint("Введи активные минуты без пауз. Умеренно — можно говорить, но трудно петь. Интенсивно — всего несколько слов до вдоха.")
            OutlinedTextField(moderate, { moderate = it }, label = { Text("Умеренно, мин") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(vigorous, { vigorous = it }, label = { Text("Интенсивно, мин") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            if (!valid) Hint("Сумма от 0 до ${row.minutes} целых минут.")
            else Hint("В зачёт · ${a!! + 2 * b!!} мин. Остальное время исключено.")
            Hint("Заменяет оценку по ЧСС только для расчёта ВОЗ. Данные в Health Connect не меняются.")
            if (prior != null) TextButton(onClick = { save(null) }) { Text("Вернуть авторасчёт") }
        }
    }, confirmButton = {
        TextButton(enabled = valid, onClick = { save(Intensity(a!! * MINUTE_MS, b!! * MINUTE_MS)) }) { Text("Сохранить") }
    }, dismissButton = { TextButton(onClick = close) { Text("Отмена") } })
}
