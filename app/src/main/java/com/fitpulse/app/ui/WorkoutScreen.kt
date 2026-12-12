package com.fitpulse.app.ui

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
import androidx.compose.material3.Surface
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
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 18.dp)
            )
            Text(
                "Лимит 40 минут. Отдых между подходами — до пульса < 120 (обычно 2–4 минуты). Прогрессия: штанга +2,5 кг, гантели +2 кг.",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)
            )
        }
        val today = plan.firstOrNull { it.day.id == todayId }
        if (today != null) {
            item {
                Card(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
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
                                    onClick = { vm.startWorkout(today.day.id) },
                                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                                ) { Text("Начать тренировку") }
                            }
                            "TENNIS" -> Text(
                                "Теннис 60 минут — надень Galaxy Watch: сессия, пульс и калории автоматически появятся во вкладке «Часы».",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                            else -> Text(
                                "По плану отдых. Начать силовую вне плана можно ниже.",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
            }
        }
        items(plan.filter { it.day.type == "GYM" && it.day.id != todayId }, key = { it.day.id }) { d ->
            Card(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("${Fmt.dow(d.day.id)} · ${d.day.name}", fontSize = 15.sp)
                        Text(
                            d.exercises.joinToString { it.name },
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { vm.startWorkout(d.day.id) }) { Text("Начать") }
                }
            }
        }
    }
}

private fun accent(type: String) = when (type) {
    "GYM" -> DayColors.gym
    "TENNIS" -> DayColors.tennis
    else -> DayColors.rest
}

// ─────────────────────── Активная тренировка ───────────────────────

@Composable
private fun ActiveWorkout(vm: AppViewModel, w: AppViewModel.WorkoutState) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var confirmFinish by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(10_000)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(w.dayName, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    val elapsedMin = ((now - w.startedAt) / 60_000).toInt()
                    Text(
                        "Прошло $elapsedMin мин из 40${if (elapsedMin > 40) " — лимит превышен" else ""}",
                        fontSize = 12.sp,
                        color = if (elapsedMin > 40) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                w.currentHr?.let { hr ->
                    Text(
                        "$hr уд/мин",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (hr >= w.restHrTarget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        LazyColumn(
            Modifier.weight(1f).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 8.dp)
        ) {
            itemsIndexed(w.exercises) { i, ex ->
                ExerciseCard(vm, ex, i)
            }
        }

        if (w.resting) {
            Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    val hrTxt = w.currentHr?.toString() ?: "—"
                    val ready = w.currentHr != null && w.currentHr < w.restHrTarget
                    Text(
                        "Отдых ${Fmt.min(w.restSecondsElapsed)} · пульс $hrTxt · цель < ${w.restHrTarget}${if (ready) " — можно подход!" else ""}",
                        fontSize = 13.sp,
                        color = if (ready) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
                    )
                    TextButton(onClick = { vm.skipRest() }) {
                        Text("Пропустить отдых", fontSize = 13.sp)
                    }
                }
            }
        }

        Button(
            onClick = { confirmFinish = true },
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
        ) { Text("Завершить тренировку") }
    }

    if (confirmFinish) {
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Завершить тренировку?") },
            text = { Text("Итоги (пульс, длительность) сохранятся и попадут во вкладку «Прогресс».") },
            confirmButton = {
                TextButton(onClick = {
                    vm.finishWorkout()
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
private fun ExerciseCard(vm: AppViewModel, ex: AppViewModel.ActiveExercise, index: Int) {
    var weight by remember(ex.name) {
        mutableStateOf(if (ex.suggestedWeightKg > 0) Fmt.kg(ex.suggestedWeightKg) else "")
    }
    var reps by remember(ex.name) {
        mutableStateOf((ex.logs.lastOrNull()?.reps ?: ex.repsMax).toString())
    }
    var showSwap by remember { mutableStateOf(false) }

    Card(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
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
                TextButton(onClick = { showSwap = true }) {
                    Icon(
                        Icons.Outlined.SwapHoriz,
                        contentDescription = "Заменить",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Заменить", fontSize = 13.sp)
                }
            }

            ex.logs.forEach { l ->
                Text(
                    "${l.setIndex}. ${if (l.weightKg > 0) Fmt.kg(l.weightKg) + " кг" else ""} × ${l.reps}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(vertical = 1.dp)
                )
            }

            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    weight, { weight = it },
                    label = { Text("Вес, кг") },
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

            val repsOk = (reps.toIntOrNull() ?: 0) > 0
            Button(
                onClick = {
                    val r = reps.toIntOrNull() ?: 0
                    if (r > 0) vm.logSet(index, r, Fmt.parseKg(weight) ?: 0.0)
                },
                enabled = repsOk,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) { Text("Записать подход ${ex.logs.size + 1}") }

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
