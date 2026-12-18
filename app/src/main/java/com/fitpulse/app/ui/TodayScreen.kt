package com.fitpulse.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.fitpulse.app.Fmt
import com.fitpulse.app.data.*
import com.fitpulse.app.health.*
import com.fitpulse.app.vm.AppViewModel
import com.fitpulse.app.vm.AppViewModel.PlanItem
import com.fitpulse.link.Sport
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Composable
internal fun Hint(text: String) {
    Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun TodayScreen(vm: AppViewModel, plan: List<PlanItem>, onStart: () -> Unit,
                         onMove: (PlanItem) -> Unit, showProgram: () -> Unit) {
    var today by remember { mutableStateOf(LocalDate.now()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        today = LocalDate.now()
        vm.refreshHealth()
    }
    LaunchedEffect(today) {
        vm.refreshPlan()
        while (today == LocalDate.now()) delay(30_000)
        today = LocalDate.now()
    }
    val sessions by vm.sessions.collectAsState()
    val logs by vm.allLogs.collectAsState()
    val health by vm.healthUi.collectAsState()
    val maxHr by vm.settings.maxHr.collectAsState()
    val active by vm.workout.collectAsState()
    val monday = Schedule.week(today)
    val entries = remember(sessions, health.workouts, today) {
        val start = monday.atStartOfDay(ZoneId.systemDefault()).toInstant()
        activitySummary(sessions, health.workouts, 30).entries.filter { it.end > start }
    }
    val completed = remember(sessions, logs) { completedWork(sessions, logs) }
    val working = remember(logs) { logs.filterNot { it.warmup }.map { it.sessionId }.toSet() }
    val planned = remember(plan, monday) {
        plan.filter { it.day.type == "GYM" }.flatMap { day ->
            day.exercises.map { MuscleWork(monday.plusDays(day.weekday - 1), it.name, it.muscleGroup, it.setsTarget) }
        }
    }
    val busy = health.checking || health.loading || !health.loaded
    var profiles by remember(entries, sessions, health.access) {
        mutableStateOf<Map<ActivityEntry, PulseProfile>?>(null)
    }
    LaunchedEffect(entries, sessions, health) {
        if (!busy) profiles = vm.analyticsProfiles(entries.filter { it.aerobic }, sessions, emptyList(),
            HealthMetric.PULSE in health.access)
    }
    var revision by remember { mutableIntStateOf(0) }
    val edits = remember(entries, revision) {
        entries.mapNotNull { row -> vm.settings.intensity(row)?.let { row to it } }.toMap()
    }
    val report = remember(entries, profiles, maxHr, edits, working, today) {
        weeklyActivity(entries, profiles.orEmpty(), maxHr, edits, working, monday, Instant.now())
    }
    var detail by rememberSaveable { mutableStateOf("") }
    BackHandler(enabled = detail.isNotEmpty()) { detail = "" }
    if (detail == "map") {
        MuscleMap(completed, planned, today, report.externalStrength) { detail = "" }
        return
    }
    if (detail == "who") {
        WeekDetails(vm, report, maxHr, busy || profiles == null, { detail = "" }) { row, value ->
            vm.settings.saveIntensity(row, value)
            revision++
        }
        return
    }
    val scheduled = plan.filter { it.day.type != "REST" }
    val done = entries.filter { it.start.atZone(ZoneId.systemDefault()).toLocalDate() >= monday }
        .mapNotNull { it.localId }.toSet()
    val doneDays = sessions.filter { session ->
        session.id in done && (session.activitySport.cardio || session.id in working) &&
            scheduled.any { it.day.id == session.dayId && it.day.isCardio == session.activitySport.cardio }
    }
        .map { it.dayId }.toSet()
    val weekday = today.dayOfWeek.value.toLong()
    var selected by rememberSaveable(today.toString()) { mutableLongStateOf(weekday) }
    val row = plan.firstOrNull { it.weekday == selected }
    val date = monday.plusDays(selected - 1)
    val nowRow = selected == weekday
    val planReport = remember(planned) { muscleReport(planned, monday, monday.plusDays(6)) }
    val fact = remember(completed, today) { muscleReport(completed, monday, today) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        .padding(top = 12.dp, bottom = 28.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text(if (nowRow) "Сегодня" else Fmt.dow(selected), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("${Fmt.dowShort(date)} · ${Fmt.dateShort(date)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            plan.forEach { item ->
                val color = when {
                    item.day.id in doneDays -> DayColors.rest
                    item.day.isCardio -> DayColors.cardio
                    item.day.type == "GYM" -> DayColors.gym
                    else -> MaterialTheme.colorScheme.outline
                }
                val picked = selected == item.weekday
                Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                    .background(if (picked) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.background)
                    .clickable { selected = item.weekday }.padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(Fmt.dow(item.weekday), fontSize = 13.sp, fontWeight = if (picked) FontWeight.Bold else FontWeight.Normal)
                    Box(Modifier.padding(top = 6.dp).size(width = 17.dp, height = 4.dp)
                        .background(color, RoundedCornerShape(4.dp)))
                }
            }
        }
        val live = active
        when {
            live != null -> SectionCard("Идёт тренировка") {
                Text(live.dayName)
                Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) { Text("Продолжить тренировку") }
            }
            row == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            row.day.type == "REST" || row.day.id in doneDays -> {
                val next = scheduled.firstOrNull { it.weekday > selected && it.day.id !in doneDays }
                val regular = vm.settings.regular()
                val upcoming = next ?: scheduled.minByOrNull { regular.weekday(it.day.id) }
                SectionCard(if (row.day.type == "REST") "По плану отдых" else "Выполнено за неделю · ${row.day.name}") {
                    if (upcoming != null) {
                        val offset = next?.weekday?.minus(1) ?: (6 + regular.weekday(upcoming.day.id))
                        val nextDate = monday.plusDays(offset)
                        Text("Далее · ${Fmt.dowShort(nextDate)}, ${Fmt.dateShort(nextDate)}")
                        Hint("${upcoming.day.name} · ${upcoming.day.durationMin} мин")
                    } else Hint("Добавь тренировку через мастер программы.")
                    TextButton(onClick = { if (next != null) selected = next.weekday else showProgram() }) {
                        Text(if (next != null) "Открыть занятие" else "Открыть программу")
                    }
                }
            }
            else -> ScheduledSession(row, vm, onStart, { onMove(row) })
        }

        SectionCard("Неделя · ${Fmt.dateShort(monday)} – ${Fmt.dateShort(monday.plusDays(6))}") {
            Text("Силовые дни · ${report.strengthDays.size}   /   план ${scheduled.count { !it.day.isCardio }}", fontSize = 14.sp)
            Text("Кардиотренировки · ${report.cardio.size}   /   план ${scheduled.count { it.day.isCardio }}", fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            Text("Аэробная активность · ВОЗ", fontWeight = FontWeight.Bold)
            if (busy || profiles == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
            else AerobicGauge(report)
            TextButton(onClick = { detail = "who" }) { Text("Ориентиры ВОЗ и минуты") }
        }
        SectionCard("Нагрузка на мышцы") {
            Text("Рабочие подходы · ${fact.total}   /   план ${planReport.total}", fontSize = 14.sp)
            val once = planReport.rows.filter { it.days.size == 1 }
            if (once.isNotEmpty()) Hint("Один день прямой работы в плане · " +
                once.joinToString { it.group.lowercase() })
            if (report.externalStrength > 0) Hint("Внешние силовые без разбивки по мышцам · ${report.externalStrength}")
            TextButton(onClick = { detail = "map" }) { Text("Карта мышц") }
        }
        Hint(when {
            health.workoutsFailed -> "Не удалось обновить Health Connect. Показан журнал FitPulse."
            HealthMetric.EXERCISE !in health.access -> "Только FitPulse. Для импорта тренировок открой «Часы»."
            else -> "FitPulse и Health Connect · зелёная отметка дня означает выполнение шаблона в FitPulse."
        })
    }
}

@Composable
private fun ScheduledSession(item: PlanItem, vm: AppViewModel, onStart: () -> Unit, move: () -> Unit) {
    val day = item.day
    var preview by remember(day.id) { mutableStateOf(false) }
    SectionCard(day.name) {
        Text("${Sport.from(day.type)?.title} · ${day.durationMin} мин", fontWeight = FontWeight.Bold,
            color = if (day.isCardio) DayColors.cardio else DayColors.gym)
        if (day.isCardio) CardioButton(day) { vm.startWorkout(day.id, it); onStart() }
        else {
            Hint("Упражнения · ${item.exercises.size}   Подходы · ${item.exercises.sumOf { it.setsTarget }}")
            Button(onClick = { vm.startWorkout(day.id); onStart() }, enabled = item.exercises.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) { Text("Начать тренировку") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (!day.isCardio && day.durationMin > 25 && item.exercises.isNotEmpty()) {
                TextButton(onClick = { preview = true }) { Text("Есть 25 минут") }
            }
            TextButton(onClick = move) { Text("Перенести") }
        }
    }
    if (preview) AlertDialog(onDismissRequest = { preview = false }, title = { Text("Короткая тренировка") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Hint("Цель — около 25 минут. Паузу не сокращаем. Изменения только на это занятие.")
                shortSession(item.exercises, day.durationMin).forEach {
                    Text("${it.name} · ${it.setsTarget} × ${it.repsMin}–${it.repsMax}", Modifier.padding(top = 10.dp))
                }
            }
        }, confirmButton = { TextButton(onClick = {
            preview = false
            vm.startWorkout(day.id, short = true)
            onStart()
        }) { Text("Начать короткую") } },
        dismissButton = { TextButton(onClick = { preview = false }) { Text("Отмена") } })
}
