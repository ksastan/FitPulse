package com.fitpulse.app.ui

import androidx.compose.material3.Checkbox

import androidx.compose.foundation.layout.BoxWithConstraints
import com.fitpulse.link.WorkoutTimer
import com.fitpulse.link.Phase

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState

import com.fitpulse.app.data.isCardio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitpulse.app.Fmt
import com.fitpulse.app.vm.AppViewModel
import kotlinx.coroutines.delay
import java.time.LocalDate

@Composable
fun WorkoutScreen(vm: AppViewModel) {
    val w = vm.workout.collectAsState().value
    if (w == null) StartView(vm) else ActiveWorkout(vm, w)
}

// ─────────────────────── Экран начала ───────────────────────

@Composable
private fun StartView(vm: AppViewModel) {
    val plan by vm.plan.collectAsState()
    val todayId = LocalDate.now().dayOfWeek.value.toLong()

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Text(
                "Тренировка",
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 18.dp)
            )
            Text(
                "Отдых между подходами — до пульса < 120 (обычно 2–4 минуты). Прогрессия: штанга +2,5 кг, гантели +2 кг.",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)
            )
        }
        val today = plan.firstOrNull { it.weekday == todayId }
        if (today != null) {
            item {
                Card(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "Сегодня · ${Fmt.dow(todayId)}",
                            fontSize = 13.sp,
                            color = accent(today.day.type)
                        )
                        Text(today.day.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 2.dp))
                        when (today.day.type) {
                            "GYM" -> {
                                Text(
                                    today.exercises.joinToString { it.name },
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                                Button(
                                    enabled = today.exercises.isNotEmpty(),
                                    onClick = { vm.startWorkout(today.day.id) },
                                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                                ) { Text("Начать тренировку") }
                            }
                            "REST" -> Text(
                                "По плану отдых. Начать занятие вне плана можно ниже.",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                            else -> CardioButton(today.day) { vm.startWorkout(today.day.id, it) }
                        }
                    }
                }
            }
        }
        items(plan.filter { it.day.type != "REST" && it.weekday != todayId }, key = { it.day.id }) { d ->
            Card(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("${Fmt.dow(d.weekday)} · ${d.day.name}", fontSize = 15.sp)
                        Text(
                            d.exercises.joinToString { it.name },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (d.day.isCardio) CardioButton(d.day) { vm.startWorkout(d.day.id, it) }
                    else TextButton(enabled = d.exercises.isNotEmpty(), onClick = { vm.startWorkout(d.day.id) }) { Text("Начать") }
                }
            }
        }
    }
}

private fun accent(type: String) = when (type) {
    "GYM" -> DayColors.gym
    "REST" -> DayColors.rest
    else -> DayColors.cardio
}

// ─────────────────────── Активная тренировка ───────────────────────

@Composable
private fun WorkoutHeader(vm: AppViewModel, w: AppViewModel.WorkoutState, now: Long) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(w.dayName, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                val elapsedMin = ((now - w.startedAt) / 60_000).toInt()
                Text(
                    "Прошло $elapsedMin мин из ${w.targetMinutes}",
                    fontSize = 12.sp,
                    color = if (elapsedMin > w.targetMinutes) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            w.currentHr?.let { hr ->
                Text(
                    "$hr уд/мин",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (hr >= WorkoutTimer.HR_TARGET) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }

    if (w.currentHr == null) {
        val status by vm.watchStatus.collectAsState()
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("♥ —  ·  $status", Modifier.weight(1f), fontSize = 12.sp)
            TextButton(enabled = !w.saving, onClick = vm::reconnectWatch) { Text("Подключить") }
        }
    }
}

@Composable
private fun ActiveWorkout(vm: AppViewModel, w: AppViewModel.WorkoutState) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var confirmFinish by remember { mutableStateOf(false) }
    LaunchedEffect(w.timer.since) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000 - (now - w.timer.since).coerceAtLeast(0) % 1000)
        }
    }

    w.recoveryUntil?.let { until ->
        val left = (until - now).coerceIn(0L, 125_000L)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            SectionCard("Восстановление ЧСС") {
                Text(if (left > 5_000) "Осталось до второго замера" else "Сохраняем измерения…")
                Text(WorkoutTimer.clock(((left - 5_000).coerceAtLeast(0) + 999).toInt() / 1000),
                    fontSize = 46.sp, fontWeight = FontWeight.Bold)
                Text("♥ ${w.currentHr ?: "—"} уд/мин", fontSize = 22.sp, color = MaterialTheme.colorScheme.tertiary)
                Text("Тренировка окончена. Оставь часы на руке до конца замера. Последние 5 секунд нужны для получения пульса.",
                    Modifier.padding(vertical = 12.dp))
                Text("Результат появится в «Прогресс → Аналитика».")
                Button(onClick = vm::finishRecovery, enabled = left > 0,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("Сохранить сейчас") }
            }
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        when (w.timer.phase) {
            Phase.SET, Phase.REST -> BoxWithConstraints(Modifier.fillMaxWidth()) {
                TrainingTimer(w, now, maxHeight < 380.dp, vm::skipRest, vm::reconnectWatch)
            }
            Phase.READY -> {
                RestComplete(w.timer, "Понятно", vm::skipRest)
                w.currentHr?.let {
                    Text("Сейчас ♥ $it уд/мин", modifier = Modifier.padding(horizontal = 16.dp), fontSize = 14.sp)
                }
            }
            Phase.IDLE -> WorkoutHeader(vm, w, now)
        }
        val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(w.nextIndex) {
            w.nextIndex?.let { scroll.animateScrollToItem(it) }
        }
        w.nextIndex?.let {
            Text("Суперсет → ${w.exercises[it].name}", color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.padding(horizontal = 16.dp))
        }
        LazyColumn(
            Modifier.weight(1f).padding(horizontal = 16.dp),
            state = scroll, contentPadding = PaddingValues(bottom = 8.dp)
        ) {
            if (w.sport.cardio) item {
                Text("Время тренировки", modifier = Modifier.padding(top = 24.dp))
                Text(Fmt.min(((now - w.startedAt) / 1000).toInt()), fontSize = 40.sp, fontWeight = FontWeight.Bold)
                Text("Средний и максимальный пульс появятся в истории после завершения.")
            }
            itemsIndexed(w.exercises) { i, ex ->
                w.exercises.find { it.original.id == ex.original.partnerId || it.original.partnerId == ex.original.id }?.let {
                    Text("Суперсет · ${it.name}", color = MaterialTheme.colorScheme.secondary, fontSize = 13.sp)
                }
                ExerciseCard(vm, ex, i, w)
            }
        }

        if (w.activeIndex == null) Button(
            enabled = !w.saving,
            onClick = { confirmFinish = true },
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
        ) { Text("Завершить тренировку") }
    }

    if (confirmFinish) {
        val feedback = remember { Feedback() }
        val stoppedAt = remember { System.currentTimeMillis() }
        var recovery by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Завершить тренировку?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Длительность и доступный пульс сохранятся в истории.")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = recovery, onCheckedChange = { recovery = it })
                        Text("Измерить восстановление ЧСС · 2 мин с часами", fontSize = 14.sp)
                    }
                    if (recovery && w.currentHr == null) Text("Нет свежего пульса. Без замеров результат недоступен.",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
                    EffortFields(feedback, w.sport.cardio)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.finishWorkout(stoppedAt, feedback.effort, feedback.note, recovery)
                    confirmFinish = false
                }) { Text("Завершить") }
            },
            dismissButton = {
                TextButton(onClick = { confirmFinish = false }) { Text("Продолжить") }
            }
        )
    }
}

@Composable
private fun ExerciseCard(vm: AppViewModel, ex: AppViewModel.ActiveExercise, index: Int, w: AppViewModel.WorkoutState) {
    var weight by androidx.compose.runtime.saveable.rememberSaveable(w.sessionId, ex.name) {
        mutableStateOf(if (ex.suggestedWeightKg > 0) Fmt.kg(ex.suggestedWeightKg) else "")
    }
    var reps by androidx.compose.runtime.saveable.rememberSaveable(w.sessionId, ex.name) {
        mutableStateOf((ex.logs.lastOrNull()?.reps ?: ex.repsMax).toString())
    }
    var showSwap by remember { mutableStateOf(false) }

    Card(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(ex.name, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        if (ex.name != ex.original.name) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "замена",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.secondaryContainer)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        "${ex.setsTarget}×${ex.repsMin}–${ex.repsMax} · ${Fmt.equipmentLabel(ex.equipment)} · ${ex.muscleGroup}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (ex.suggestionNote.isNotEmpty() && ex.logs.isEmpty()) {
                        Text(ex.suggestionNote, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                    }
                }
                TextButton(enabled = w.activeIndex == null && !w.saving, onClick = { showSwap = true }) {
                    Icon(
                        Icons.Outlined.SwapHoriz,
                        contentDescription = "Заменить",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Заменить", fontSize = 13.sp)
                }
            }

            if (ex.original.notes.isNotBlank()) Text(ex.original.notes, fontSize = 12.sp)
            ex.logs.forEach { l ->
                Text(
                    "${l.setIndex}. ${l.exerciseName} · ${if (l.weightKg > 0) Fmt.kg(l.weightKg) + " кг" else ""} × ${l.reps}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(vertical = 1.dp)
                )
                l.avgHr?.let { Text("Средний $it · пик ${l.maxHr} уд/мин", fontSize = 12.sp) }
            }

            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    weight, { weight = it },
                    label = { Text(if (ex.equipment == "BODYWEIGHT") "Доп. кг (0)" else "Вес, кг") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(
                    reps, { reps = it },
                    label = { Text("Повторения") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }

            val kg = if (weight.isBlank()) 0.0 else Fmt.parseKg(weight)
            val count = reps.toIntOrNull()
            if (w.activeIndex == index) {
                Button(
                    onClick = { vm.logSet(index, count ?: 0, kg ?: 0.0) },
                    enabled = !w.saving && count != null && count > 0 && kg != null && kg.isFinite() && kg >= 0,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                ) { Text("Завершить и записать подход") }
                TextButton(onClick = vm::cancelSet) { Text("Отменить подход") }
            } else {
                Button(onClick = { vm.beginSet(index) }, enabled = w.activeIndex == null && !w.saving,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Text("Начать подход ${ex.logs.size + 1} из ${ex.setsTarget}")
                }
            }

            vm.progressionHint(ex)?.let {
                Text(
                    it,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }

    if (showSwap) {
        SwapDialog(vm, index, onDismiss = { showSwap = false })
    }
}

/** Диалог замены упражнения на альтернативу той же мышечной группы. */
@Composable
private fun SwapDialog(vm: AppViewModel, index: Int, onDismiss: () -> Unit) {
    val w = vm.workout.collectAsState().value ?: return
    val ex = w.exercises.getOrNull(index) ?: return

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Заменить «${ex.name}»") },
        text = {
            Column {
                Text(
                    "Тренажёр занят? Выбери альтернативу на ту же мышечную группу (${ex.muscleGroup}). " +
                            "Записанные подходы сохранятся, сам план не изменится.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (ex.name != ex.original.name) {
                    SwapRow(
                        "Вернуться к «${ex.original.name}»",
                        "оригинал плана · ${Fmt.equipmentLabel(ex.original.equipment)}"
                    ) {
                        vm.swapExercise(index, -1L)
                        onDismiss()
                    }
                }
                ex.alternatives.forEach { a ->
                    SwapRow(
                        a.name,
                        "${Fmt.equipmentLabel(a.equipment)} · шаг +${Fmt.kg(a.progressionStepKg)} кг"
                    ) {
                        vm.swapExercise(index, a.id)
                        onDismiss()
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
private fun SwapRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick)
            .padding(12.dp)
    ) {
        Text(title, fontSize = 14.sp)
        Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
