package com.fitpulse.app.ui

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
fun ProgressScreen(vm: AppViewModel) {
    val sessions by vm.sessions.collectAsState()
    val allLogs by vm.allLogs.collectAsState()
    val bodyWeight by vm.bodyWeight.collectAsState()
    val plan by vm.plan.collectAsState()

    var weightInput by remember { mutableStateOf("") }
    var pickExercise by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }

    val finished = sessions.filter { it.finishedAt != null }.sortedBy { it.startedAt }

    // Объём каждой тренировки (сумма вес × повторения)
    val volume = finished.takeLast(12).map { s ->
        val v = allLogs.filter { it.sessionId == s.id }.sumOf { it.weightKg * it.reps }.toFloat()
        Fmt.dateShort(LocalDate.parse(s.date)) to v
    }

    // e1RM (формула Эпли) по выбранному упражнению
    val names = allLogs.map { it.exerciseName }.distinct()
    val e1rm = selected?.let { n ->
        allLogs.filter { it.exerciseName == n }
            .groupBy { it.sessionId }
            .mapNotNull { (_, logs) ->
                val best = logs.maxByOrNull { it.weightKg * (1.0 + it.reps / 30.0) }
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
                "Прогресс",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 18.dp)
            )
            Text(
                "Объём тренировок, расчётный максимум (e1RM) и вес тела",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
            )
        }

        item {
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

        item {
            SectionCard("Объём тренировок, кг (вес × повторения)") {
                if (volume.isEmpty()) {
                    Text(
                        "Ещё нет завершённых тренировок.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    BarChart(volume)
                }
            }
        }

        item {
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

        item {
            SectionCard("История тренировок") {
                if (finished.isEmpty()) {
                    Text(
                        "Ещё нет завершённых тренировок.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                finished.asReversed().take(8).forEach { s ->
                    val vol = allLogs.filter { it.sessionId == s.id }.sumOf { it.weightKg * it.reps }.toInt()
                    val hr = s.avgHr?.let { " · пульс ${s.minHr}/${it}/${s.maxHr}" } ?: ""
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(
                            "${Fmt.dateShort(LocalDate.parse(s.date))} · ${dayNames[s.dayId] ?: "Тренировка"}",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            "${s.durationMin} мин · объём $vol кг$hr",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
