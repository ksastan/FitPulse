package com.fitpulse.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.runtime.saveable.rememberSaveable

import com.fitpulse.app.data.activitySport
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitpulse.app.Fmt
import com.fitpulse.app.vm.AppViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun ProgressScreen(vm: AppViewModel, history: Boolean = false) {
    if (history) {
        ProgressContent(vm, true)
        return
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshHealth() }
    var analytics by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = if (analytics) 1 else 0) {
            Tab(selected = !analytics, onClick = { analytics = false }, text = { Text("Обзор") })
            Tab(selected = analytics, onClick = { analytics = true }, text = { Text("Аналитика") })
        }
        if (analytics) AnalyticsScreen(vm) else ProgressContent(vm, false)
    }
}

@Composable
private fun ProgressContent(vm: AppViewModel, history: Boolean) {
    val importMessage by vm.importMessage.collectAsState()
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.importHistory(it)
    }
    val sessions by vm.sessions.collectAsState()
    val allLogs by vm.allLogs.collectAsState()
    val bodyWeight by vm.bodyWeight.collectAsState()
    val plan by vm.plan.collectAsState()

    var weightInput by remember { mutableStateOf("") }
    var pickExercise by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }

    val finished = sessions.filter { it.finishedAt != null }.sortedBy { it.startedAt }

    // Объём каждой тренировки (сумма вес × повторения)
    val volume = finished.filter { !it.activitySport.cardio }.takeLast(12).map { s ->
        val v = allLogs.filter { it.sessionId == s.id && !it.warmup }.sumOf { it.weightKg * it.reps }.toFloat()
        Fmt.dateShort(LocalDate.parse(s.date)) to v
    }

    // e1RM (формула Эпли) по выбранному упражнению
    val ids = finished.map { it.id }.toSet()
    val completed = allLogs.filter { it.sessionId in ids }
    val names = completed.map { it.exerciseName }.distinct()
    val e1rm = selected?.let { n ->
        completed.filter { it.exerciseName == n }
            .groupBy { it.sessionId }
            .mapNotNull { (_, logs) ->
                val best = logs.filterNot { it.warmup }.maxByOrNull { it.weightKg * (1.0 + it.reps / 30.0) }
                best?.let { b -> b.timestamp to (b.weightKg * (1.0 + b.reps / 30.0)).toFloat() }
            }
            .sortedBy { it.first }
            .map { (ts, v) ->
                Fmt.dateShort(Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate()) to v
            }
    } ?: emptyList()

    val weightPoints = bodyWeight.takeLast(20).map { Fmt.dateShort(LocalDate.parse(it.date)) to it.weightKg.toFloat() }
    val dayNames = plan.associate { it.day.id to it.day.name }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Text(
                if (history) "История" else "Прогресс",
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 18.dp)
            )
            Text(
                if (history) "Подходы, интервалы отдыха и пульс" else "Активность, силовые показатели и пульс",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
            )
        }

        if (!history) item {
            val health by vm.healthUi.collectAsState()
            ActivityCard(finished, health, vm::refreshHealth)
        }
        if (!history) item {
            SectionCard("Вес тела") {
                if (weightPoints.size >= 2) {
                    LineChart(weightPoints)
                } else {
                    Text(
                        "Запиши вес минимум дважды, чтобы увидеть график.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        weightInput, { weightInput = it },
                        label = { Text("Сегодняшний вес, кг") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        Fmt.parseKg(weightInput)?.let {
                            vm.logBodyWeight(it)
                            weightInput = ""
                        }
                    }) { Text("Записать") }
                }
            }
        }

        if (!history) item {
            SectionCard("Объём силовых, кг (вес × повторения)") {
                if (volume.isEmpty()) {
                    Text(
                        "Ещё нет завершённых силовых тренировок.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    BarChart(volume)
                }
            }
        }

        if (!history) item {
            SectionCard("Прогресс по упражнению (e1RM, кг)") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        selected ?: "Упражнение не выбрано",
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { pickExercise = true }) { Text("Выбрать") }
                }
                if (e1rm.size >= 2) {
                    LineChart(e1rm, lineColor = MaterialTheme.colorScheme.primary)
                } else {
                    Text(
                        "Недостаточно данных: выполни упражнение минимум в двух тренировках.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (!history) item {
            val name = selected ?: completed.lastOrNull()?.exerciseName
            val message by vm.syncMessage.collectAsState()
            SectionCard("Пульс в упражнении") {
                TextButton(onClick = { pickExercise = true }) { Text(name ?: "Выбрать упражнение") }
                val logs = completed.filter { it.exerciseName == name && it.avgHr != null }
                val points = finished.mapNotNull { session ->
                    val group = logs.filter { it.sessionId == session.id }
                    if (group.isEmpty()) null else {
                        val mean = group.sumOf { it.avgHr!! * (it.samples ?: 1) }.toFloat() /
                            group.sumOf { it.samples ?: 1 }
                        Triple(Fmt.dateShort(LocalDate.parse(session.date)), mean, group.maxOf { it.maxHr ?: it.avgHr!! })
                    }
                }.takeLast(12)
                if (points.size > 1) LineChart(points.map { it.first to it.second }, lineColor = MaterialTheme.colorScheme.tertiary)
                points.asReversed().forEach { (date, mean, peak) ->
                    Text("$date · средний ${mean.toInt()} · пик $peak уд/мин", fontSize = 13.sp)
                }
                Text("Только во время подходов. Прочерк означает, что измерений нет. После синхронизации Samsung Health можно обновить последние 12 тренировок.", fontSize = 12.sp)
                TextButton(onClick = vm::refreshPulse) { Text("Обновить пульс с часов") }
                if (message.isNotEmpty()) Text(message, fontSize = 12.sp)
            }
        }
        if (history) item {
            SectionCard("История тренировок") {
                if (importMessage.isNotEmpty()) Text(importMessage, fontSize = 14.sp)
                if (finished.isEmpty()) {
                    TextButton(onClick = { importFile.launch(arrayOf("*/*")) }) {
                        Text("Перенести журнал из файла FitPulse")
                    }
                    Text(
                        "Выбери свой файл fitpulse-history.json до первой тренировки и записи веса.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                finished.asReversed().forEach { s ->
                    var expanded by remember(s.id) { mutableStateOf(false) }
                    val vol = allLogs.filter { it.sessionId == s.id && !it.warmup }.sumOf { it.weightKg * it.reps }.toInt()
                    val hr = s.avgHr?.let { " · средний $it · пик ${s.maxHr} уд/мин" } ?: ""
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(
                            "${Fmt.dateShort(LocalDate.parse(s.date))} · ${s.planName ?: dayNames[s.dayId] ?: "Тренировка"}",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "${s.durationMin} мин" + (if (s.activitySport.cardio) "" else " · объём $vol кг") + hr,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        s.effort?.let { Text("Усилие · $it из 10", fontSize = 13.sp) }
                        s.gameNote?.let { Text(it, fontSize = 13.sp) }
                        val sessionLogs = completed.filter { it.sessionId == s.id }
                        HistoryActions(vm, s, sessionLogs)
                        if (sessionLogs.isNotEmpty()) TextButton(onClick = { expanded = !expanded }) {
                            Text(if (expanded) "Свернуть" else "Подходы и пульс")
                        }
                        if (expanded) sessionLogs.forEach { log ->
                            if (log.warmup) Hint("Разминка")
                            Text("${log.exerciseName} · ${Fmt.kg(log.weightKg)} кг × ${log.reps}", fontSize = 14.sp)
                            val pause = log.restBeforeSec?.let { Fmt.min(it) } ?: "—"
                            Text("Пауза до · $pause   Ср/пик · ${log.avgHr ?: "—"}/${log.maxHr ?: "—"}",
                                color = MaterialTheme.colorScheme.secondary, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }

    if (pickExercise) {
        AlertDialog(
            onDismissRequest = { pickExercise = false },
            title = { Text("Упражнение") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (names.isEmpty()) {
                        Text("Нет записанных подходов.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    names.forEach { n ->
                        Text(
                            n,
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selected = n
                                    pickExercise = false
                                }
                                .padding(vertical = 8.dp),
                            fontSize = 15.sp
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { pickExercise = false }) { Text("Отмена") }
            }
        )
    }
}
