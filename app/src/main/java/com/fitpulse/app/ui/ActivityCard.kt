package com.fitpulse.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitpulse.app.Fmt
import com.fitpulse.app.data.WorkoutSessionEntity
import com.fitpulse.app.health.HealthMetric
import com.fitpulse.app.health.activitySummary
import com.fitpulse.app.vm.AppViewModel
import java.time.ZoneId

@Composable
fun ActivityCard(sessions: List<WorkoutSessionEntity>, health: AppViewModel.HealthUi, refresh: () -> Unit) {
    var days by rememberSaveable { mutableIntStateOf(7) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val summary = remember(sessions, health, days) { activitySummary(sessions, health.workouts, days) }
    val busy = health.loading || health.checking || !health.loaded
    SectionCard("Активность") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            for (period in listOf(7, 30)) {
                FilterChip(selected = days == period, onClick = { days = period }, label = { Text("$period дней") })
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = refresh, enabled = !busy) { Text("Обновить") }
        }
        Text("${summary.minutes} мин", fontSize = 26.sp, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary)
        Text("Тренировок · ${summary.entries.size}     Активных дней · ${summary.activeDays}", fontSize = 14.sp)
        Spacer(Modifier.height(8.dp))
        for ((label, rows) in summary.bySport.entries.sortedByDescending { e -> e.value.sumOf { it.minutes } }) {
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text("$label · ${rows.size}", Modifier.weight(1f), fontSize = 14.sp)
                Text("${rows.sumOf { it.minutes }} мин", fontSize = 14.sp)
            }
        }
        if (summary.rated.isNotEmpty()) {
            Text("Нагрузка кардио · ${summary.load} усл. ед.", Modifier.padding(top = 8.dp))
            Text("Минуты × усилие. С оценкой · ${summary.rated.size}", fontSize = 12.sp)
        }
        val source = when {
            busy -> "Обновляем данные Health Connect…"
            !health.available -> "Только FitPulse. Health Connect недоступен."
            health.workoutsFailed -> "Только FitPulse. Не удалось прочитать занятия из Health Connect."
            HealthMetric.EXERCISE !in health.access -> "Только FitPulse. Для импорта открой «Часы» и разреши чтение тренировок."
            else -> "FitPulse + Health Connect · дополнительных занятий ${summary.entries.count { it.external != null }}"
        }
        Text(source, Modifier.padding(top = 8.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (summary.entries.isNotEmpty()) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "Свернуть" else "Показать тренировки")
            }
        }
        if (expanded) summary.entries.forEach { row ->
            HorizontalDivider(Modifier.padding(vertical = 6.dp))
            val date = row.start.atZone(ZoneId.systemDefault())
            val title = row.external?.title ?: row.label
            Text("${Fmt.dateShort(date.toLocalDate())} · $title · ${row.minutes} мин", fontSize = 14.sp)
            Text(buildString {
                append(if (row.external != null) "Health Connect" else "FitPulse")
                row.avgHr?.let { append(" · средний $it") }
                row.maxHr?.let { append(" · пик $it") }
                if (row.maxHr != null || row.avgHr != null) append(" уд/мин")
                row.effort?.let { append(" · усилие $it/10") }
                row.external?.calories?.let { append(" · $it ккал") }
            }, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
