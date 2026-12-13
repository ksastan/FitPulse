package com.fitpulse.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitpulse.app.Fmt
import com.fitpulse.app.vm.AppViewModel
import java.time.Duration
import java.time.ZoneId

@Composable
fun WatchScreen(vm: AppViewModel, onLaunchHealthPermissions: () -> Unit) {
    val ui by vm.healthUi.collectAsState()
    LaunchedEffect(Unit) { vm.refreshHealth() }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Text(
                "Часы и здоровье",
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 18.dp)
            )
            Text(
                "Galaxy Watch 6 Classic → Samsung Health → Health Connect → FitPulse",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
            )
        }

        // ── Статус Health Connect ──
        item {
            SectionCard("Health Connect") {
                when {
                    !ui.loaded -> Text(
                        "Проверяю доступ…",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    !ui.available -> Text(
                        "Health Connect не найден. Установи приложение Health Connect (Google Play) или обнови его. " +
                                "На Android 14 он встроен: Настройки → Безопасность и конфиденциальность → Health Connect.",
                        fontSize = 13.sp
                    )
                    ui.needPermissions -> Column {
                        Text("Разреши чтение: пульс, шаги, калории, сон, тренировки.", fontSize = 13.sp)
                        Button(
                            onClick = onLaunchHealthPermissions,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        ) { Text("Разрешить доступ") }
                    }
                    else -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Данные подключены",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { vm.refreshHealth() }) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Обновить")
                        }
                    }
                }
            }
        }

        if (!ui.needPermissions && ui.available) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatCell("Шаги сегодня", ui.todaySteps.toString(), Modifier.weight(1f))
                    StatCell("Активные калории", "${ui.todayActiveCalories.toInt()} ккал", Modifier.weight(1f))
                    StatCell("Сон", ui.lastNightSleepMinutes?.let { Fmt.sleep(it) } ?: "—", Modifier.weight(1f))
                }
            }
            item {
                SectionCard("Шаги, 14 дней") {
                    BarChart(ui.stepsHistory.takeLast(14).map { Fmt.dateShort(it.first) to it.second.toFloat() })
                }
            }
            item {
                SectionCard("Сон, часов (7 ночей)") {
                    BarChart(
                        ui.sleepHistory.map { Fmt.dowShort(it.nightDate) to it.minutes / 60f },
                        barColor = MaterialTheme.colorScheme.secondary
                    )
                }
            }
            item {
                SectionCard("Тренировки с часов (30 дней)") {
                    if (ui.workouts.isEmpty()) {
                        Text(
                            "Нет записанных сессий. Запусти «Силовая тренировка» или «Теннис» на часах — запись появится здесь.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    ui.workouts.forEach { wo ->
                        val start = wo.startTime.atZone(ZoneId.systemDefault())
                        val minutes = Duration.between(wo.startTime, wo.endTime).toMinutes()
                        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(wo.title, fontSize = 14.sp)
                                Text(
                                    "${start.dayOfMonth} ${monthShort(start.monthValue)} · $minutes мин",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                (wo.avgHr?.let { "$it уд/мин · " } ?: "") + "${wo.calories ?: "—"} ккал",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // ── Инструкция подключения ──
        item {
            SectionCard("Как подключить часы") {
                Text(
                    "1. Galaxy Watch носится как обычно — данные автоматически синхронизируются с Samsung Health на телефоне.",
                    fontSize = 13.sp
                )
                Text(
                    "2. В Samsung Health открой Настройки (⋮) → «Health Connect» и включи синхронизацию всех типов данных: пульс, шаги, калории, сон, упражнения.",
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
                Text(
                    "3. На Android 14: Настройки телефона → Безопасность и конфиденциальность → Health Connect.",
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
                Text(
                    "4. Вернись сюда и нажми «Разрешить доступ». Данные подтягиваются при каждом открытии вкладки.",
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }
}

private fun monthShort(m: Int) =
    listOf("янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")[m - 1]

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp)) {
            Text(value, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
