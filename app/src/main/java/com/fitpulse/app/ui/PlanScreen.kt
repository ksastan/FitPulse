package com.fitpulse.app.ui

import com.fitpulse.app.data.isCardio
import com.fitpulse.link.Sport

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.BackHandler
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
import com.fitpulse.app.data.ProgramDraft
import com.fitpulse.app.data.Schedule
import com.fitpulse.app.data.partnersFor
import java.time.LocalDate
import com.fitpulse.app.defaultStepKg
import com.fitpulse.app.vm.AppViewModel
import kotlinx.coroutines.launch

internal enum class PlanPage { TODAY, PROGRAM, WHO, MUSCLES }

@Composable
fun PlanScreen(vm: AppViewModel, onStartWorkout: () -> Unit) {
    val active by vm.workout.collectAsState()
    var page by rememberSaveable { mutableStateOf(PlanPage.TODAY) }
    val program = page == PlanPage.PROGRAM
    var edit by rememberSaveable { mutableStateOf(false) }
    val home = { page = PlanPage.TODAY; edit = false }
    BackHandler(enabled = page != PlanPage.TODAY, onBack = home)
    val plan by vm.plan.collectAsState()
    var wizard by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (wizard && active == null && plan.size == 7) {
        val regular = vm.settings.regular()
        ProgramWizard(ProgramDraft(plan.sortedBy { regular.weekday(it.day.id) }.map { it.day },
            plan.flatMap { it.exercises }), onClose = { wizard = false }) {
            vm.replaceProgram(draft = it)
            wizard = false
            edit = false
        }
    }
    val scope = rememberCoroutineScope()

    var moving by remember { mutableStateOf<AppViewModel.PlanItem?>(null) }
    var pairing by remember { mutableStateOf<ExerciseEntity?>(null) }
    var deleting by remember { mutableStateOf<ExerciseEntity?>(null) }
    moving?.let { row ->
        var weekly by remember { mutableStateOf(false) }
        val schedule = if (weekly) vm.settings.regular() else vm.settings.schedule()
        val monday = Schedule.week(LocalDate.now())
        AlertDialog(onDismissRequest = { moving = null }, title = { Text("Перенести · ${row.day.name}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Switch(checked = weekly, onCheckedChange = { weekly = it })
                        Text(if (weekly) "  Каждую неделю" else "  Только на этой неделе")
                    }
                    Text("Если день занят, тренировки поменяются местами.", fontSize = 12.sp)
                    schedule.order.forEachIndexed { index, id ->
                        val target = index + 1L
                        val other = plan.first { it.day.id == id }.day
                        val date = if (weekly) "" else " " + Fmt.dateShort(monday.plusDays(index.toLong()))
                        TextButton(enabled = id != row.day.id || (weekly && row.weekday != target),
                            onClick = { vm.move(row.day.id, target, weekly); moving = null }) {
                            Text("${Fmt.dow(target)}$date · ${other.name}")
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = { moving = null }) { Text("Отмена") } })
    }
    pairing?.let { row ->
        AlertDialog(onDismissRequest = { pairing = null }, title = { Text("Суперсет · ${row.name}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Выбери второе упражнение")
                    plan.flatMap { it.exercises }.partnersFor(row.id).forEach { partner ->
                        TextButton(onClick = {
                            scope.launch { vm.pair(row.id, partner.id) }
                            pairing = null
                        }) { Text(partner.name) }
                    }
                }
            }, confirmButton = { TextButton(onClick = { pairing = null }) { Text("Отмена") } })
    }
    deleting?.let { row ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Удалить «${row.name}»?") },
            text = { Text("Замены и связь суперсета будут удалены. История сохранится.") },
            confirmButton = { TextButton(onClick = {
                scope.launch { vm.deleteExerciseSuspend(row) }
                deleting = null
            }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Отмена") } })
    }

    var editExercise by remember { mutableStateOf<ExerciseEntity?>(null) }
    var altsExercise by remember { mutableStateOf<ExerciseEntity?>(null) }
    var addDayId by remember { mutableStateOf<Long?>(null) }

    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = if (program) 1 else 0) {
            Tab(selected = !program, onClick = home, text = { Text("Сегодня") })
            Tab(selected = program, onClick = { page = PlanPage.PROGRAM }, text = { Text("Программа") })
        }
        if (!program) {
            TodayScreen(vm, plan, onStartWorkout, onMove = { moving = it }, page = page, navigate = { page = it })
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 16.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item {
                    Text(
                        plan.filter { it.day.type != "REST" }.joinToString("   ·   ") {
                            Fmt.dow(it.weekday) + if (it.day.type == "GYM") " зал" else " ${Sport.from(it.day.type)?.title}"
                        },
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
                    )
                }
                item {
                    if (active == null) {
                        Row {
                            OutlinedButton(onClick = { edit = !edit }) { Text(if (edit) "Готово" else "Изменить") }
                            TextButton(enabled = plan.size == 7, onClick = { wizard = true }) { Text("Мастер программы") }
                        }
                        if (edit) TextButton(onClick = { vm.replaceProgram(restore = true) }) { Text("Вернуть предыдущую программу") }
                    } else TextButton(onClick = onStartWorkout) { Text("Продолжить тренировку") }
                }
                items(plan, key = { it.day.id }) { item ->
                    DayCard(
                        edit = edit && active == null,
                        active = active != null,
                        onPair = { pairing = it },
                        onReorder = { id, delta -> scope.launch { vm.reorder(id, delta) } },
                        onUnpair = { id -> scope.launch { vm.pair(id, null) } },
                        weekday = item.weekday,
                        onMove = { moving = item },
                        day = item.day,
                        exercises = item.exercises,
                        onEdit = { editExercise = it },
                        onAlts = { altsExercise = it },
                        onDelete = { deleting = it },
                        onAdd = { addDayId = item.day.id },
                        onStart = {
                            vm.startWorkout(item.day.id, it)
                            onStartWorkout()
                        }
                    )
                }
            }

        }
    }

    // ── Диалог: изменить упражнение ──
    editExercise?.let { base ->
        ExerciseEditDialog(
            base = base,
            dayId = base.dayId,
            onDelete = {
                val e = editExercise
                deleting = e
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
    onReorder: (Long, Int) -> Unit,
    onUnpair: (Long) -> Unit, weekday: Long, onMove: () -> Unit,
    day: PlanDayEntity,
    exercises: List<ExerciseEntity>,
    onEdit: (ExerciseEntity) -> Unit,
    onAlts: (ExerciseEntity) -> Unit,
    onDelete: (ExerciseEntity) -> Unit,
    onAdd: () -> Unit,
    onStart: (Sport?) -> Unit
) {
    val accent = when (day.type) {
        "GYM" -> DayColors.gym
        "REST" -> DayColors.rest
        else -> DayColors.cardio
    }
    val isToday = java.time.LocalDate.now().dayOfWeek.value.toLong() == weekday

    Card(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(Fmt.dow(weekday), color = accent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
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

            if (day.type != "REST" && !active) {
                TextButton(onClick = onMove) { Text("Перенести") }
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
                        if (edit) IconButton(onClick = { onEdit(e) }) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Изменить", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (edit) IconButton(onClick = { onDelete(e) }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Удалить", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (edit) Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onAlts(e) }) { Text("Альтернативы") }
                        TextButton(enabled = i > 0, onClick = { onReorder(e.id, -1) }) { Text("Выше") }
                        TextButton(enabled = i < exercises.lastIndex, onClick = { onReorder(e.id, 1) }) { Text("Ниже") }
                    }
                    val first = exercises.find { it.partnerId == e.id }
                    val partner = first ?: exercises.find { it.id == e.partnerId }
                    if (partner != null) {
                        Text("↳ Суперсет · ${partner.name}", color = MaterialTheme.colorScheme.secondary, fontSize = 13.sp)
                        if (edit) TextButton(onClick = { onUnpair(first?.id ?: e.id) }) { Text("Разъединить") }
                    } else if (edit && exercises.partnersFor(e.id).isNotEmpty()) {
                        TextButton(onClick = { onPair(e) }) { Text("Добавить суперсет") }
                    }
                }
                if (edit) TextButton(onClick = onAdd) {
                    Icon(Icons.Outlined.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Добавить упражнение")
                }
                if (!active && exercises.isNotEmpty()) Button(
                    onClick = { onStart(null) },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = accent)
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Начать тренировку")
                }
            } else if (day.isCardio) {
                if (!active) CardioButton(day) { onStart(it) }
            }
        }
    }
}

@Composable
internal fun ExerciseEditDialog(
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
    var rest by remember { mutableStateOf(base?.restSec?.toString().orEmpty()) }
    val validRest = rest.isBlank() || rest.toIntOrNull()?.let { it in 15..600 } == true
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
                OutlinedTextField(rest, { rest = it }, label = { Text("Отдых, сек (15–600)") },
                    placeholder = { Text("По пульсу") }, singleLine = true, isError = !validRest,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                OutlinedTextField(
                    notes, { notes = it },
                    label = { Text("Заметки") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && validRest &&
                (step.isBlank() || Fmt.parseKg(step)?.let { it.isFinite() && it >= 0 } == true), onClick = {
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
                    restSec = rest.toIntOrNull(),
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

    var editing by remember { mutableStateOf<ExerciseAlternativeEntity?>(null) }
    LaunchedEffect(ex.id) { alts = vm.alternativesFor(ex.id) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Альтернативы: ${ex.name}") },
        text = {
            val scroll = rememberScrollState()
            LaunchedEffect(editing?.id) {
                if (editing != null) scroll.animateScrollTo(scroll.maxValue)
            }
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(scroll)) {
                Text(
                    "Группа · ${ex.muscleGroup}. «Сделать основным» поменяет упражнения местами в программе. Замена во время тренировки действует один раз.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                alts.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.name, fontSize = 14.sp)
                            TextButton(onClick = {
                                scope.launch {
                                    vm.promoteAlternative(a.id)
                                    onDismiss()
                                }
                            }) { Text("Сделать основным", fontSize = 12.sp) }
                            Text(
                                "${Fmt.equipmentLabel(a.equipment)} · шаг +${Fmt.kg(a.progressionStepKg)} кг",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = {
                            editing = a
                            name = a.name
                            equipment = a.equipment
                            step = Fmt.kg(a.progressionStepKg)
                        }) { Icon(Icons.Outlined.Edit, contentDescription = "Изменить замену") }
                        IconButton(onClick = {
                            scope.launch {
                                vm.deleteAlternativeSuspend(a)
                                if (editing?.id == a.id) {
                                    editing = null
                                    name = ""
                                }
                                alts = vm.alternativesFor(ex.id)
                            }
                        }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Удалить", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (alts.isEmpty()) {
                    Text("Замен пока нет.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            TextButton(enabled = name.isNotBlank() && !name.trim().equals(ex.name, true) &&
                alts.none { it.id != editing?.id && it.name.equals(name.trim(), true) } && Fmt.parseKg(step)?.let { it.isFinite() && it >= 0 } == true,
                onClick = {
                val n = name.trim()
                if (n.isNotEmpty()) {
                    val original = editing
                    val value = Fmt.parseKg(step) ?: defaultStepKg(equipment)
                    val code = equipment
                    scope.launch {
                        if (original == null) vm.addAlternativeSuspend(ex.id, n, code, value)
                        else vm.editAlternative(original.copy(name = n, equipment = code, progressionStepKg = value))
                        alts = vm.alternativesFor(ex.id)
                    }
                    editing = null
                    name = ""
                }
            }) { Text(if (editing == null) "Добавить" else "Сохранить") }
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
