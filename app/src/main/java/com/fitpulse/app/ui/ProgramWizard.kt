package com.fitpulse.app.ui

import com.fitpulse.link.Sport
import com.fitpulse.app.data.isCardio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.fitpulse.app.Fmt
import com.fitpulse.app.data.*
import com.google.gson.Gson

private val draftSaver = Saver<ProgramDraft, String>(
    save = { Gson().toJson(it) },
    restore = { Gson().fromJson(it, ProgramDraft::class.java) }
)

@Composable
fun ProgramWizard(initial: ProgramDraft, onClose: () -> Unit, onSave: (ProgramDraft) -> Unit) {
    var draft by rememberSaveable(stateSaver = draftSaver) { mutableStateOf(initial) }
    var step by rememberSaveable { mutableStateOf(0) }
    var index by rememberSaveable { mutableStateOf(0) }
    val sessions = draft.days.filter { it.type != "REST" }
    val selected = sessions.getOrNull(index) ?: sessions.firstOrNull()
    val missing = sessions.firstOrNull { it.type == "GYM" && draft.forDay(it.id).isEmpty() }
    fun back() {
        if (step > 0) step-- else onClose()
    }

    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BackHandler { back() }
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.systemBarsPadding().imePadding().padding(horizontal = 18.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Мастер программы", fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text("Отмена") }
                }
                Text("${step + 1} из 3  ·  " + listOf("Неделя", "Занятия", "Проверка")[step],
                    color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                if (step == 1) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        sessions.forEachIndexed { i, day ->
                            val weekday = draft.days.indexOf(day) + 1L
                            FilterChip(selected = selected == day, onClick = { index = i }, label = {
                                Text(Fmt.dow(weekday) + if (day.type == "GYM") " · Зал" else " · Кардио")
                            })
                        }
                    }
                }
                key(step, if (step == 1) selected?.id else null) {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        when (step) {
                            0 -> {
                                Text("Выбери занятие для каждого дня. Разовые переносы на этой неделе сохранятся.",
                                    fontSize = 14.sp)
                                Row {
                                    TextButton(onClick = { draft = ProgramDraft(initial.days.map {
                                        PlanDayEntity(it.id, "REST", "Отдых", 0)
                                    }, emptyList()) }) { Text("С чистого листа") }
                                    TextButton(onClick = { draft = initial }) { Text("Текущий план") }
                                }
                                draft.days.forEachIndexed { position, day ->
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(Fmt.dow(position + 1L), Modifier.width(30.dp), fontWeight = FontWeight.Bold)
                                        listOf("GYM" to "Зал", "CARDIO" to "Кардио", "REST" to "Отдых").forEach { (type, title) ->
                                            FilterChip(selected = day.type == type || (type == "CARDIO" && day.isCardio),
                                                onClick = { if (type != "CARDIO" || !day.isCardio) draft = draft.assign(day, type) },
                                                label = { Text(title, fontSize = 13.sp) })
                                        }
                                    }
                                }
                            }
                            1 -> selected?.let { day ->
                                DaySetup(day, draft, change = { draft = it })
                            }
                            else -> {
                                Text("Проверь постоянное расписание. Предыдущую программу можно вернуть через «Изменить».",
                                    fontSize = 14.sp)
                                draft.days.forEachIndexed { position, day ->
                                    if (day.type != "REST") SectionCard("${Fmt.dow(position + 1L)} · ${day.name}") {
                                        Text("${day.durationMin} мин", color = MaterialTheme.colorScheme.primary)
                                        if (day.type == "GYM") draft.forDay(day.id).forEach { e ->
                                            Text("${e.name} · ${e.setsTarget}×${e.repsMin}–${e.repsMax}", fontSize = 14.sp)
                                        }
                                    }
                                }
                                Text("Замены, суперсеты и порядок упражнений можно изменить в плане.", fontSize = 13.sp)
                            }
                        }
                    }
                }
                if (step == 1 && missing != null) {
                    TextButton(onClick = { index = sessions.indexOf(missing) }) {
                        Text("Добавь упражнения · ${Fmt.dow(draft.days.indexOf(missing) + 1L)}")
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (step > 0) TextButton(onClick = ::back) { Text("Назад") }
                    Button(onClick = {
                        if (step == 2) onSave(draft)
                        else {
                            if (step == 0) index = sessions.indexOf(missing).coerceAtLeast(0)
                            step++
                        }
                    }, enabled = if (step == 0) sessions.isNotEmpty() else draft.valid(),
                        modifier = Modifier.weight(1f)) {
                        Text(listOf("К занятиям", "Проверить план", "Сохранить программу")[step])
                    }
                }
            }
        }
    }
}

@Composable
private fun DaySetup(day: PlanDayEntity, draft: ProgramDraft, change: (ProgramDraft) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    var group by rememberSaveable { mutableStateOf("Грудь") }
    val rows = draft.forDay(day.id)
    OutlinedTextField(day.name, { change(draft.change(day.copy(name = it.take(50)))) },
        label = { Text("Название занятия") }, singleLine = true, isError = day.name.isBlank(),
        modifier = Modifier.fillMaxWidth())
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Длительность", Modifier.weight(1f))
        TextButton(enabled = day.durationMin > 5, onClick = {
            change(draft.change(day.copy(durationMin = day.durationMin - 5)))
        }) { Text("−") }
        Text("${day.durationMin} мин")
        TextButton(enabled = day.durationMin < 240, onClick = {
            change(draft.change(day.copy(durationMin = day.durationMin + 5)))
        }) { Text("+") }
    }
    if (day.isCardio) {
        Text("Вид кардио по плану", fontWeight = FontWeight.Bold)
        Sport.cardioTypes.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pair.forEach { sport ->
                    FilterChip(selected = day.type == sport.name, label = { Text(sport.title) },
                        onClick = {
                            val name = if (day.name == Sport.from(day.type)?.title) sport.title else day.name
                            change(draft.change(day.copy(type = sport.name, name = name)))
                        })
                }
            }
        }
        Text("Перед стартом можно выбрать другой вид спорта на один раз.")
        return
    }
    Text("Упражнения · ${rows.size}", fontWeight = FontWeight.Bold)
    rows.forEach { row ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${row.name} · ${row.setsTarget}×${row.repsMin}–${row.repsMax}", Modifier.weight(1f), fontSize = 14.sp)
            TextButton(onClick = { change(draft.remove(row.id)) }) { Text("Убрать") }
        }
    }
    listOf("Ноги", "Плечи").filter { groupName -> draft.selectedRows().none { it.muscleGroup == groupName } }.forEach { groupName ->
        val additions = Training.additions(day.id, groupName)
        OutlinedButton(onClick = { change(additions.fold(draft) { plan, row -> plan.add(row) }) }) {
            Text(if (groupName == "Ноги") "+ Жим ногами и сгибание ног" else "+ Подъём гантелей в стороны")
        }
    }
    Text("Каталог", fontWeight = FontWeight.Bold)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Training.catalog.keys.forEach { name ->
            FilterChip(selected = group == name, onClick = { group = name }, label = { Text(name) })
        }
    }
    Training.catalog.getValue(group).forEachIndexed { i, name ->
        val present = rows.any { it.name.equals(name, true) }
        TextButton(enabled = !present, onClick = {
            change(draft.add(Training.exercise(day.id, group, i, 3, 8, 12)))
        }) { Text(if (present) "✓ $name" else "+ $name") }
    }
    OutlinedButton(onClick = { custom = true }) { Text("Своё упражнение") }
    if (custom) ExerciseEditDialog(null, day.id, onSave = {
        change(draft.add(it))
        custom = false
    }, onDelete = null, onDismiss = { custom = false })
}
