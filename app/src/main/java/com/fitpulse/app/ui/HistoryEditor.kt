package com.fitpulse.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitpulse.app.Fmt
import com.fitpulse.app.health.HealthExport
import com.fitpulse.app.data.*
import com.fitpulse.app.vm.AppViewModel
import java.time.LocalDate

@Composable
fun HistoryActions(vm: AppViewModel, session: WorkoutSessionEntity, logs: List<SetLogEntity>) {
    var delete by remember(session.id) { mutableStateOf(false) }
    var edit by remember(session.id) { mutableStateOf(false) }
    val exporting by vm.exporting.collectAsState()
    val busy = exporting == session.id
    val status = when {
        busy -> "Запись в Health Connect…"
        session.exportState == HealthExport.SENT -> "Health Connect · тренировка и пульс сохранены"
        session.exportState == HealthExport.SESSION_ONLY -> "Health Connect · тренировка без замеров FitPulse"
        session.exportState == HealthExport.BUSY -> "Другое приложение вело тренировку. Повторная запись пропущена."
        session.exportState == HealthExport.DENIED -> "Нужен доступ · Часы → Разрешить запись"
        session.exportState == HealthExport.FAILED -> "Health Connect недоступен или запись не удалась"
        session.exportState == HealthExport.PENDING -> "Ожидает записи в Health Connect"
        else -> null
    }
    if (status != null) Text(status, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
    if (!busy && HealthExport.retryable(session.exportState)) {
        TextButton(onClick = { vm.retryExport(session.id) }) { Text("Повторить запись") }
    }
    Row {
        TextButton(onClick = { edit = true }) { Text("Изменить") }
        TextButton(onClick = { delete = true }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
    }
    if (delete) AlertDialog(
        onDismissRequest = { delete = false },
        title = { Text("Удалить тренировку за ${session.date}?") },
        text = { Text("Все подходы и пульс этой тренировки исчезнут из FitPulse. Запись в Health Connect сохранится. Отменить удаление нельзя.") },
        confirmButton = { TextButton(onClick = { delete = false; vm.deleteHistory(session.id) }) {
            Text("Удалить тренировку", color = MaterialTheme.colorScheme.error)
        } },
        dismissButton = { TextButton(onClick = { delete = false }) { Text("Отмена") } }
    )
    if (edit) HistoryDialog(session, logs, { edit = false }) { vm.saveHistory(it); edit = false }
}

private data class Entry(val name: String, val weight: String, val reps: String,
                         val group: String?, val warmup: Boolean)

@Composable
private fun HistoryDialog(session: WorkoutSessionEntity, logs: List<SetLogEntity>,
                          close: () -> Unit, save: (HistoryEdit) -> Unit) {
    val context = LocalContext.current
    var date by remember { mutableStateOf(LocalDate.parse(session.date)) }
    var minutes by remember { mutableStateOf(session.durationMin.toString()) }
    val rows = remember(logs.map { it.id }) {
        logs.map { Entry(it.exerciseName, it.weightKg.toString().removeSuffix(".0").replace('.', ','), it.reps.toString(), it.muscleGroup ?: catalogGroup(it.exerciseName), it.warmup) }
            .toMutableStateList()
    }
    val feedback = remember(session.id) { Feedback(session.effort, session.gameNote.orEmpty()) }
    val draft = editHistory(session.copy(effort = feedback.effort, gameNote = feedback.note.trim().ifEmpty { null }), date, minutes.toIntOrNull() ?: -1, logs.mapIndexed { i, row ->
        row.copy(muscleGroup = rows[i].group, warmup = rows[i].warmup, exerciseName = rows[i].name, reps = rows[i].reps.toIntOrNull() ?: 0,
            weightKg = Fmt.parseKg(rows[i].weight) ?: -1.0)
    })
    AlertDialog(onDismissRequest = close, title = { Text("Изменить тренировку") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    android.app.DatePickerDialog(context, { _, y, m, d -> date = LocalDate.of(y, m + 1, d) },
                        date.year, date.monthValue - 1, date.dayOfMonth).apply {
                        datePicker.maxDate = System.currentTimeMillis()
                    }.show()
                }) { Text("Дата · $date") }
                OutlinedTextField(minutes, { minutes = it }, label = { Text("Длительность, мин") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                EffortFields(feedback, session.activitySport.cardio)
                Text("Средний и пиковый пульс сохранятся. При изменении длительности зоны и восстановление потребуют исходных замеров. Health Connect не изменится.", fontSize = 12.sp)
                rows.forEachIndexed { index, entry ->
                    Text("Подход ${index + 1}", color = MaterialTheme.colorScheme.primary)
                    OutlinedTextField(entry.name, { rows[index] = entry.copy(name = it, group = catalogGroup(it)) },
                        label = { Text("Упражнение") }, singleLine = true)
                    var open by remember { mutableStateOf(false) }
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            TextButton(onClick = { open = true }) { Text(entry.group ?: "Группа мышц") }
                            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                com.fitpulse.app.MUSCLE_GROUPS.forEach { group ->
                                    DropdownMenuItem(text = { Text(group) }, onClick = {
                                        rows[index] = entry.copy(group = group)
                                        open = false
                                    })
                                }
                            }
                        }
                        Checkbox(entry.warmup, { rows[index] = entry.copy(warmup = it) })
                        Text("Разминка", fontSize = 13.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(entry.weight, { rows[index] = entry.copy(weight = it) },
                            label = { Text("Кг") }, modifier = Modifier.weight(1f), singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        OutlinedTextField(entry.reps, { rows[index] = entry.copy(reps = it) },
                            label = { Text("Повторы") }, modifier = Modifier.weight(1f), singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    }
                }
            }
        },
        confirmButton = {
            Column {
                if (draft == null) Text("Проверь поля. Длительность должна включать последний подход.",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                TextButton(enabled = draft != null, onClick = { draft?.let(save) }) { Text("Сохранить") }
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Отмена") } })
}
