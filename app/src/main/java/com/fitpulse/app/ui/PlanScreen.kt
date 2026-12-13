package com.fitpulse.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitpulse.app.EQUIPMENT_CODES
import com.fitpulse.app.Fmt
import com.fitpulse.app.MUSCLE_GROUPS
import com.fitpulse.app.data.ExerciseAlternativeEntity
import com.fitpulse.app.data.ExerciseEntity
import com.fitpulse.app.data.PlanDayEntity
import com.fitpulse.app.defaultStepKg
import com.fitpulse.app.vm.AppViewModel
import kotlinx.coroutines.launch

@Composable
fun PlanScreen(vm: AppViewModel, onStartWorkout: () -> Unit) {
    val active by vm.workout.collectAsState()
    var edit by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Заменить силовые дни?") },
        text = { Text("Пн · Жим, турник, бабочка + нижний блок.\nПт · Тяга штанги, брусья, верхний блок.\nТекущую версию можно будет вернуть.") },
        confirmButton = { TextButton(onClick = { vm.replaceProgram(); confirm = false }) { Text("Применить") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } }
    )
    val plan by vm.plan.collectAsState()
    val scope = rememberCoroutineScope()

    var editExercise by remember { mutableStateOf<ExerciseEntity?>(null) }
    var altsExercise by remember { mutableStateOf<ExerciseEntity?>(null) }
    var addDayId by remember { mutableStateOf<Long?>(null) }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Text(
                "Программа",
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 18.dp)
            )
            Text(
                "Пн и Пт · силовые до 40 мин   /   Вт · теннис 60 мин",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
            )
        }
        item {
            if (active == null) {
                Row {
                    OutlinedButton(onClick = { edit = !edit }) { Text(if (edit) "Готово" else "Изменить") }
                    TextButton(onClick = { confirm = true }) { Text("Шаблон «Зал + теннис»") }
                }
                if (edit) TextButton(onClick = { vm.replaceProgram(restore = true) }) { Text("Вернуть предыдущую программу") }
            } else TextButton(onClick = onStartWorkout) { Text("Продолжить тренировку") }
        }
        items(plan, key = { it.day.id }) { item ->
            DayCard(
                edit = edit && active == null,
                active = active != null,
                onPair = { scope.launch { vm.updateExerciseSuspend(it) } },
                day = item.day,
                exercises = item.exercises,
                onEdit = { editExercise = it },
                onAlts = { altsExercise = it },
                onDelete = { ex -> scope.launch { vm.deleteExerciseSuspend(ex) } },
                onAdd = { addDayId = item.day.id },
                onStart = {
                    vm.startWorkout(item.day.id)
                    onStartWorkout()
                }
            )
        }
    }

    // ── Диалог: изменить упражнение ──
    editExercise?.let { base ->
        ExerciseEditDialog(
            base = base,
            dayId = base.dayId,
            onDelete = {
                val e = editExercise
                if (e != null) scope.launch { vm.deleteExerciseSuspend(e) }
                editExercise = null
            },
            onSave = { entity ->
                scope.launch { vm.updateExerciseSuspend(entity) }
                editExercise = null
            },
            onDismiss = { editExercise = null }
        )
    }

    // ── Диалог: новое упражнение ──
    addDayId?.let { dayId ->
        ExerciseEditDialog(
            base = null,
            dayId = dayId,
            onDelete = null,
            onSave = { entity ->
                scope.launch { vm.addExerciseSuspend(entity) }
                addDayId = null
            },
            onDismiss = { addDayId = null }
        )
    }

    // ── Диалог: альтернативы ──
    altsExercise?.let { ex ->
        AlternativesDialog(vm = vm, ex = ex, onDismiss = { altsExercise = null })
    }
}

@Composable
private fun DayCard(
    edit: Boolean, active: Boolean, onPair: (ExerciseEntity) -> Unit,
    day: PlanDayEntity,
    exercises: List<ExerciseEntity>,
    onEdit: (ExerciseEntity) -> Unit,
    onAlts: (ExerciseEntity) -> Unit,
    onDelete: (ExerciseEntity) -> Unit,
    onAdd: () -> Unit,
    onStart: () -> Unit
) {
    val accent = when (day.type) {
        "GYM" -> DayColors.gym
        "TENNIS" -> DayColors.tennis
        else -> DayColors.rest
    }
    val isToday = java.time.LocalDate.now().dayOfWeek.value.toLong() == day.id

    Card(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Fmt.dow(day.id), color = accent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(10.dp))
                Text(day.name, fontSize = 16.sp, modifier = Modifier.weight(1f))
                if (isToday) {
                    Text(
                        "сегодня",
                        fontSize = 11.sp,
                        color = accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(accent.copy(alpha = 0.15f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                }
                if (day.durationMin > 0) {
                    Text("${day.durationMin} мин", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (day.type == "GYM") {
                exercises.forEachIndexed { i, e ->
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}.", color = accent, fontSize = 14.sp)
                        Spacer(Modifier.width(6.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.name, fontSize = 15.sp)
                            Text(
                                "${e.setsTarget}×${e.repsMin}–${e.repsMax} · +${Fmt.kg(e.progressionStepKg)} кг · ${e.muscleGroup} · ${Fmt.equipmentLabel(e.equipment)}",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (edit) IconButton(onClick = { onAlts(e) }) {
                            Icon(Icons.Outlined.SwapHoriz, contentDescription = "Альтернативы", tint = MaterialTheme.colorScheme.secondary)
                        }
                        if (edit) IconButton(onClick = { onEdit(e) }) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Изменить", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (edit) IconButton(onClick = { onDelete(e) }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Удалить", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val next = exercises.getOrNull(i + 1)
                    if (e.partnerId != null) {
                        Text("↳ Суперсет · ${exercises.find { it.id == e.partnerId }?.name.orEmpty()}",
                            color = MaterialTheme.colorScheme.secondary, fontSize = 13.sp)
                        if (edit) TextButton(onClick = { onPair(e.copy(partnerId = null)) }) { Text("Разъединить") }
                    } else if (edit && next != null && next.partnerId == null && exercises.none { it.partnerId == e.id }) {
                        TextButton(onClick = { onPair(e.copy(partnerId = next.id)) }) { Text("Суперсет со следующим") }
                    }
                }
                if (edit) TextButton(onClick = onAdd) {
                    Icon(Icons.Outlined.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Добавить упражнение")
                }
                if (!active && exercises.isNotEmpty()) Button(
                    onClick = onStart,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = accent)
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Начать тренировку")
                }
            } else if (day.type == "TENNIS") {
                Text(
                    "Теннис 60 минут. Надень Galaxy Watch — сессия, пульс и калории автоматически попадут во вкладку «Часы».",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun ExerciseEditDialog(
    base: ExerciseEntity?,
    dayId: Long,
    onSave: (ExerciseEntity) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(base?.name ?: "") }
    var muscle by remember { mutableStateOf(base?.muscleGroup ?: "Грудь") }
    var equipment by remember { mutableStateOf(base?.equipment ?: "BARBELL") }
    var sets by remember { mutableStateOf(base?.setsTarget ?: 4) }
    var repsMin by remember { mutableStateOf(base?.repsMin ?: 6) }
    var repsMax by remember { mutableStateOf(base?.repsMax ?: 8) }
    var step by remember { mutableStateOf(base?.let { Fmt.kg(it.progressionStepKg) } ?: "2,5") }
    var notes by remember { mutableStateOf(base?.notes ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (base == null) "Новое упражнение" else "Изменить упражнение") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    name, { name = it },
                    label = { Text("Название") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                if (base != null && muscle != base.muscleGroup) {
                    Text("При смене группы список замен будет составлен заново.", fontSize = 12.sp)
                }
                Text("Мышечная группа", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp)) {
                    MUSCLE_GROUPS.forEach { m ->
                        SelectChip(m, m == muscle, { muscle = m })
                        Spacer(Modifier.width(6.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Оборудование", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp)) {
                    EQUIPMENT_CODES.forEach { code ->
                        SelectChip(Fmt.equipmentLabel(code), code == equipment, { equipment = code })
                        Spacer(Modifier.width(6.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Stepper("Подходы", sets, { sets = it }, 1..10)
                Stepper("Мин. повторения", repsMin, { repsMin = it }, 1..30)
                Stepper("Макс. повторения", repsMax, { repsMax = it }, 1..30)
                OutlinedTextField(
                    step, { step = it },
                    label = { Text("Шаг прогрессии, кг (по умолчанию ${Fmt.kg(defaultStepKg(equipment))})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
                OutlinedTextField(
                    notes, { notes = it },
                    label = { Text("Заметки") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val n = name.trim()
                if (n.isEmpty()) return@TextButton
                val s = (Fmt.parseKg(step) ?: defaultStepKg(equipment)).coerceAtLeast(0.0)
                val rMin = repsMin.coerceIn(1, 30)
                val rMax = repsMax.coerceIn(rMin, 30)
                val entity = (base ?: ExerciseEntity(
                    dayId = dayId,
                    name = n,
                    muscleGroup = muscle,
                    equipment = equipment,
                    setsTarget = sets.coerceIn(1, 10),
                    repsMin = rMin,
                    repsMax = rMax,
                    progressionStepKg = s
                )).copy(
                    name = n,
                    muscleGroup = muscle,
                    equipment = equipment,
                    setsTarget = sets.coerceIn(1, 10),
                    repsMin = rMin,
                    repsMax = rMax,
                    progressionStepKg = s,
                    notes = notes.trim()
                )
                onSave(entity)
            }) { Text("Сохранить") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
                }
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        }
    )
}

@Composable
private fun AlternativesDialog(vm: AppViewModel, ex: ExerciseEntity, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var alts by remember { mutableStateOf<List<ExerciseAlternativeEntity>>(emptyList()) }
    var name by remember { mutableStateOf("") }
    var equipment by remember { mutableStateOf("MACHINE") }
    var step by remember { mutableStateOf("2,5") }

    LaunchedEffect(ex.id) { alts = vm.alternativesFor(ex.id) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Альтернативы: ${ex.name}") },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "2–3 упражнения на ту же мышечную группу (${ex.muscleGroup}). Если тренажёр занят — переключаешься одним касанием во время тренировки, план не меняется.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                alts.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.name, fontSize = 14.sp)
                            Text(
                                "${Fmt.equipmentLabel(a.equipment)} · шаг +${Fmt.kg(a.progressionStepKg)} кг",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = {
                            scope.launch {
                                vm.deleteAlternativeSuspend(a)
                                alts = vm.alternativesFor(ex.id)
                            }
                        }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Удалить", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (alts.isEmpty()) {
                    Text("Список пуст — добавь хотя бы две альтернативы.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    name, { name = it },
                    label = { Text("Название альтернативы") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Оборудование", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp)) {
                    EQUIPMENT_CODES.forEach { code ->
                        SelectChip(Fmt.equipmentLabel(code), code == equipment, { equipment = code })
                        Spacer(Modifier.width(6.dp))
                    }
                }
                OutlinedTextField(
                    step, { step = it },
                    label = { Text("Шаг прогрессии, кг") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val n = name.trim()
                if (n.isNotEmpty()) {
                    scope.launch {
                        vm.addAlternativeSuspend(ex.id, n, equipment, Fmt.parseKg(step) ?: defaultStepKg(equipment))
                        alts = vm.alternativesFor(ex.id)
                    }
                    name = ""
                }
            }) { Text("Добавить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Готово") }
        }
    )
}

@Composable
private fun SelectChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
            .border(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                RoundedCornerShape(50)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text,
            fontSize = 13.sp,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun Stepper(label: String, value: Int, onChange: (Int) -> Unit, range: IntRange) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp)
        OutlinedButton(onClick = { if (value > range.first) onChange(value - 1) }) { Text("−") }
        Text(
            value.toString(),
            Modifier.padding(horizontal = 12.dp),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
        OutlinedButton(onClick = { if (value < range.last) onChange(value + 1) }) { Text("+") }
    }
}
