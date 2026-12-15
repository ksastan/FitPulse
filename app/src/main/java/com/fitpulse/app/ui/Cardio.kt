package com.fitpulse.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitpulse.app.data.PlanDayEntity
import com.fitpulse.link.Sport

@Composable
fun CardioButton(day: PlanDayEntity, start: (Sport) -> Unit) {
    var open by remember(day.id) { mutableStateOf(false) }
    Button(onClick = { open = true }) { Text("Начать кардио") }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Выбери вид спорта") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("По плану · ${Sport.from(day.type)?.title}. Выбор только на сегодня.", fontSize = 14.sp)
                Sport.cardioTypes.sortedByDescending { it.name == day.type }.forEach { sport ->
                    TextButton(onClick = {
                        open = false
                        start(sport)
                    }, modifier = Modifier.fillMaxWidth()) { Text(sport.title) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Отмена") } }
    )
}

class Feedback(initialEffort: Int? = null, initialNote: String = "") {
    var effort by mutableStateOf(initialEffort)
    var note by mutableStateOf(initialNote)
}

@Composable
fun EffortFields(feedback: Feedback, showNote: Boolean) {
    Text("Усилие за всю тренировку · RPE", Modifier.padding(top = 12.dp))
    Text("1 — очень легко, 10 — максимум. Можно пропустить.", fontSize = 13.sp)
    (1..10).chunked(5).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            row.forEach { value ->
                val selected = feedback.effort == value
                FilledTonalButton(onClick = { feedback.effort = if (selected) null else value },
                    modifier = Modifier.weight(1f).padding(horizontal = 2.dp),
                    contentPadding = PaddingValues(0.dp),
                    colors = if (selected) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors()
                ) { Text(value.toString()) }
            }
        }
    }
    if (showNote) OutlinedTextField(feedback.note, { feedback.note = it.take(240) },
        label = { Text("Заметка для себя") }, placeholder = { Text("Парная игра, 6:4, 7:5") },
        maxLines = 3, modifier = Modifier.fillMaxWidth())
}
