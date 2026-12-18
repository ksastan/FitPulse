package com.fitpulse.app.ui

import androidx.compose.foundation.lazy.LazyListState

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitpulse.app.Fmt
import com.fitpulse.app.health.*
import com.fitpulse.app.vm.AppViewModel
import java.time.ZoneId
import java.util.Locale

private val colors = listOf(0xFF8495AE, 0xFF64B5F6, 0xFF39D5B6, 0xFF9ED05C, 0xFFFFB64A, 0xFFFF715B)
    .map { Color(it) }
private fun number(n: Double) = String.format(Locale.US, "%.1f", n).removeSuffix(".0").replace('.', ',')
private fun time(ms: Long) = Fmt.min((ms / 1000).toInt())
private fun ActivityEntry.key() = localId?.let { "local-$it" } ?: "hc-${external?.id}-$start"
private fun ActivityEntry.title() = "${Fmt.dateShort(start.atZone(ZoneId.systemDefault()).toLocalDate())} · ${external?.title ?: label}"

@Composable
fun AnalyticsScreen(vm: AppViewModel, list: LazyListState = rememberLazyListState()) {
    val sessions by vm.sessions.collectAsState()
    val logs by vm.allLogs.collectAsState()
    val health by vm.healthUi.collectAsState()
    val maxHr by vm.settings.maxHr.collectAsState()
    var days by rememberSaveable { mutableIntStateOf(7) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var setup by rememberSaveable { mutableStateOf(false) }
    val busy = health.loading || health.checking || !health.loaded
    val summary = remember(sessions, health, days) { activitySummary(sessions, health.workouts, days) }
    val rows = summary.entries
    val local = remember(sessions) { sessions.associateBy { it.id } }
    val byLog = remember(logs) { logs.associateBy { it.id } }
    var profiles by remember(summary, logs, health) { mutableStateOf<Map<ActivityEntry, PulseProfile>?>(null) }
    LaunchedEffect(summary, logs, health) {
        if (!busy) profiles = vm.analyticsProfiles(rows, sessions, logs, HealthMetric.PULSE in health.access)
    }
    val chosen = rows.find { it.key() == selected }
    val visible = chosen?.let { listOf(it) } ?: rows
    val report = remember(visible, profiles, maxHr) {
        LoadReport(visible, visible.mapNotNull { profiles?.get(it) }, maxHr)
    }
    val detail = rememberLazyListState()
    LaunchedEffect(chosen?.key()) { if (chosen != null) detail.scrollToItem(0) }
    BackHandler(enabled = chosen != null) { selected = null }
    if (setup) MaxHeartDialog(maxHr, { setup = false }) {
        vm.settings.setMaxHr(it)
        setup = false
    }
    LazyColumn(state = if (chosen == null) list else detail, modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 28.dp)) {
        item {
            if (chosen == null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7, 30).forEach { n ->
                        FilterChip(selected = n == days, onClick = { selected = null; days = n },
                            label = { Text("$n дней") })
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = vm::refreshHealth, enabled = !busy) { Text("Обновить") }
                }
                Text("Тренировок · ${rows.size}     Время · ${summary.minutes} мин", fontWeight = FontWeight.Bold)
            } else {
                TextButton(onClick = { selected = null }) { Text("← Все тренировки за $days дней") }
                Text(chosen.title(), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("${chosen.minutes} мин · ${if (chosen.external == null) "FitPulse" else "Health Connect"}")
            }
            if (profiles == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            if (!busy) Caption(when {
                health.workoutsFailed -> "Данные Health Connect не загрузились. Показан журнал FitPulse."
                HealthMetric.EXERCISE !in health.access -> "Только FitPulse. Для импорта открой «Часы» и разреши чтение тренировок."
                HealthMetric.PULSE !in health.access -> "Для пульса из Health Connect разреши чтение ЧСС на вкладке «Часы»."
                else -> if (chosen == null) "FitPulse и Health Connect · внешних занятий ${rows.count { it.external != null }}" else ""
            })
        }
        item { LoadCard(report, chosen) }
        item { ZoneCard(report) { setup = true } }
        item {
            SectionCard("Восстановление ЧСС") {
                RecoveryRows("После тренировки", report.recoveries)
                if (visible.any { it.type == com.fitpulse.link.Sport.GYM.healthType }) {
                    HorizontalDivider(Modifier.padding(vertical = 10.dp))
                    RecoveryRows("После подходов", report.pauses)
                }
                Caption("Снижение от ЧСС в конце нагрузки. Минус означает рост. Для замера после занятия выбери «Измерить восстановление ЧСС» при завершении с часами.")
                if (chosen != null) profiles?.get(chosen)?.sets?.forEach { (id, value) ->
                    val log = byLog[id] ?: return@forEach
                    Text("${log.exerciseName} · подход ${log.setIndex}", Modifier.padding(top = 8.dp), fontSize = 14.sp)
                    Caption("Через 1 мин · ${value.drop60 ?: "—"}     2 мин · ${value.drop120 ?: "—"} уд/мин")
                }
            }
        }
        if (chosen == null) {
            item {
                Text("По тренировкам", fontWeight = FontWeight.Bold, fontSize = 17.sp,
                    modifier = Modifier.padding(vertical = 10.dp))
                if (rows.isEmpty() && !busy) Caption("За этот период завершённых тренировок нет.")
            }
            items(rows) { row ->
                Row(Modifier.fillMaxWidth().clickable { selected = row.key() }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(row.title(), fontWeight = FontWeight.Medium)
                        Caption(listOfNotNull("${row.minutes} мин",
                            row.met?.let { "${number(it)} MET" },
                            row.effort?.let { "RPE $it/10" },
                            if (row.external == null) local[row.localId]?.planName else "Health Connect").joinToString(" · "))
                    }
                    Text("›", fontSize = 26.sp, color = MaterialTheme.colorScheme.primary)
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun Caption(value: String) {
    if (value.isNotEmpty()) Text(value, fontSize = 13.sp, lineHeight = 18.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Metric(label: String, result: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 15.sp)
        Text(result, color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun LoadCard(report: LoadReport, chosen: ActivityEntry?) {
    SectionCard("Тренировочная нагрузка") {
        val n = report.rows.size
        val total = report.estimates.takeIf { it.isNotEmpty() }?.sum()
        val minutes = report.rows.filter { it.met != null }.sumOf { it.durationMs } / 60_000.0
        val met = total?.takeIf { minutes > 0 }?.div(minutes)
        Metric("MET · оценка", met?.let { number(it) } ?: "—")
        Metric("MET-мин", total?.let { number(it) } ?: "—", MaterialTheme.colorScheme.primary)
        Caption("Средняя интенсивность и её сумма за минуты занятий. По виду спорта оценено ${report.estimates.size} из $n.")
        HorizontalDivider(Modifier.padding(vertical = 10.dp))
        Metric("Session RPE", report.ratings.takeIf { it.isNotEmpty() }?.let { number(it.sum()) } ?: "—",
            MaterialTheme.colorScheme.secondary)
        Caption(chosen?.effort?.let { "Усилие $it из 10 × минуты занятия." }
            ?: "Минуты × усилие от 1 до 10. Оценено ${report.ratings.size} из $n. Оценку можно добавить в «Истории» FitPulse.")
        HorizontalDivider(Modifier.padding(vertical = 10.dp))
        Metric("TRIMP · Эдвардс", report.breakdown?.trimp?.let { number(it) } ?: "—", MaterialTheme.colorScheme.tertiary)
        Caption("Минуты в каждой зоне умножаются на её номер. Ниже 50% ЧССмакс нагрузка не начисляется.")
    }
}

@Composable
private fun ZoneCard(report: LoadReport, setup: () -> Unit) {
    SectionCard("Время в пульсовых зонах") {
        val max = report.maxHr
        TextButton(onClick = setup) {
            Text(if (max == null) "Указать максимальную ЧСС" else "ЧССмакс · $max уд/мин   Изменить")
        }
        if (max == null) Caption("Укажи свою максимальную ЧСС для расчёта зон и TRIMP.")
        val zones = report.breakdown
        if (report.coveredMs == 0L) {
            Caption("Нет серии замеров ЧСС. Одного среднего или пикового значения недостаточно.")
        } else {
            Caption("ЧСС записана · ${time(report.coveredMs)} из ${time(report.totalMs)} (мин:с) · ${report.coveragePercent}%")
            if (zones != null && max != null) {
                for (i in 5 downTo 0) {
                    val bounds = when (i) {
                        0 -> "< ${boundary(max, 1)}"
                        5 -> "≥ ${boundary(max, 5)}"
                        else -> "${boundary(max, i)}–${boundary(max, i + 1) - 1}"
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (i == 0) "< 50%" else "Зона $i", color = colors[i], fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("   $bounds уд/мин", fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text(time(zones.ms[i]), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                    val bar = RoundedCornerShape(4.dp)
                    Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(7.dp).clip(bar).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(zones.ms[i].toFloat() / zones.coveredMs).clip(bar).background(colors[i]))
                    }
                }
            }
        }
        Caption("Промежутки между замерами дольше 10 секунд исключены.")
    }
}

@Composable
private fun RecoveryRows(title: String, rows: List<Recovery>) {
    Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.secondary)
    val first = rows.mapNotNull { it.drop60 }
    val second = rows.mapNotNull { it.drop120 }
    if (rows.isEmpty()) {
        Caption("Нет замеров в конце нагрузки и через 1 или 2 минуты.")
        return
    }
    if (rows.size == 1) {
        val r = rows.first()
        Caption("Конец · ${r.atStop}     1 мин · ${r.at60 ?: "—"}     2 мин · ${r.at120 ?: "—"} уд/мин")
    }
    fun mean(values: List<Int>) = if (values.isEmpty()) "—" else number(values.average())
    Metric("HRR1 · через 1 мин", mean(first))
    Metric("HRR2 · через 2 мин", mean(second))
    Caption("Среднее снижение в уд/мин. Замеров через 1 мин · ${first.size}, через 2 мин · ${second.size}.")
    if (second.isNotEmpty()) Caption("Скорость снижения за 2 мин · ${number(second.average() / 2)} уд/мин за каждую минуту.")
}

@Composable
internal fun MaxHeartDialog(current: Int?, close: () -> Unit, save: (Int?) -> Unit) {
    var text by rememberSaveable { mutableStateOf(current?.toString().orEmpty()) }
    val bpm = text.toIntOrNull()?.takeIf { it in 100..250 }
    AlertDialog(onDismissRequest = close, title = { Text("Максимальная ЧСС") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Укажи известную максимальную ЧСС. Пик одной тренировки может быть ниже. Изменение пересчитает зоны и TRIMP за весь период.")
            OutlinedTextField(text, { text = it.filter(Char::isDigit).take(3) }, singleLine = true,
                label = { Text("ЧССмакс, уд/мин") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = text.isNotEmpty() && bpm == null, supportingText = { Text("От 100 до 250 уд/мин") })
            if (current != null) TextButton(onClick = { save(null) }) { Text("Сбросить ЧССмакс") }
        }
    }, confirmButton = { TextButton(enabled = bpm != null, onClick = { save(bpm) }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = close) { Text("Отмена") } })
}
