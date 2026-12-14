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
import androidx.compose.material3.OutlinedButton
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.fitpulse.app.health.HealthMetric
import com.fitpulse.app.health.HealthExport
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
fun WatchScreen(
    vm: AppViewModel,
    onLaunchHealthPermissions: () -> Unit,
    onLaunchExportPermissions: () -> Unit,
    onOpenHealthSettings: () -> Unit
) {
    val ui by vm.healthUi.collectAsState()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshHealth() }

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
                "Запускай занятие только в FitPulse. Часы передают пульс напрямую. Samsung Health сможет прочитать итог через Health Connect.",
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
                    else -> Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                when {
                                    ui.checking -> "Проверяю разрешения…"
                                    ui.access.complete -> "Чтение разрешено"
                                    ui.access.enabled.isEmpty() -> "Требуется доступ к данным"
                                    else -> "Частичный доступ"
                                },
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(enabled = !ui.checking, onClick = vm::refreshHealth) {
                                Icon(Icons.Outlined.Refresh, contentDescription = "Обновить")
                            }
                        }
                        if (ui.access.enabled.isNotEmpty()) {
                            Text("Разрешено · " + ui.access.enabled.joinToString { it.label },
                                color = MaterialTheme.colorScheme.tertiary, fontSize = 13.sp)
                        }
                        if (HealthMetric.PULSE in ui.access) {
                            Text(when {
                                ui.pulse != null -> "Health Connect за 2 минуты · ${ui.pulse} уд/мин"
                                ui.loading -> "Читаю данные…"
                                else -> "Нет свежего замера за 2 минуты. Проверь синхронизацию Samsung Health."
                            }, fontSize = 13.sp)
                        } else {
                            Text("Для чтения истории пульса разреши «Пульс».", fontSize = 13.sp)
                        }
                        ui.error?.let {
                            Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 8.dp))
                        }
                        if (!ui.access.complete) {
                            Button(
                                onClick = onLaunchHealthPermissions,
                                enabled = !ui.checking,
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                            ) { Text(if (ui.access.enabled.isEmpty()) "Разрешить доступ" else "Разрешить ещё") }
                        }
                        OutlinedButton(onClick = onOpenHealthSettings, modifier = Modifier.fillMaxWidth()) {
                            Text("Настройки Health Connect")
                        }
                    }
                }
            }
        }

        if (ui.available) item {
            SectionCard("Запись в Health Connect") {
                val granted = ui.access.granted
                val ready = granted.containsAll(HealthExport.permissions)
                Text(if (ready) "После завершения FitPulse сохранит вид занятия, длительность и замеры пульса."
                    else "Разреши FitPulse записывать тренировки и пульс после завершения занятия.", fontSize = 13.sp)
                if (!ready) Button(onClick = onLaunchExportPermissions, enabled = !ui.checking,
                    modifier = Modifier.fillMaxWidth()) { Text("Разрешить запись") }
                Text("В разрешениях Health Connect для Samsung Health включи чтение тренировок и пульса.",
                    fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }

        if (ui.available && !ui.loading && ui.access.enabled.isNotEmpty()) {
            if (ui.access.enabled.any { it in listOf(HealthMetric.STEPS, HealthMetric.ACTIVE, HealthMetric.SLEEP) }) item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (HealthMetric.STEPS in ui.access) StatCell("Шаги сегодня", ui.todaySteps.toString(), Modifier.weight(1f))
                    if (HealthMetric.ACTIVE in ui.access) StatCell("Активные калории", "${ui.todayActiveCalories.toInt()} ккал", Modifier.weight(1f))
                    if (HealthMetric.SLEEP in ui.access) StatCell("Сон", ui.lastNightSleepMinutes?.let { Fmt.sleep(it) } ?: "—", Modifier.weight(1f))
                }
            }
            if (HealthMetric.STEPS in ui.access) item {
                SectionCard("Шаги, 14 дней") {
                    BarChart(ui.stepsHistory.takeLast(14).map { Fmt.dateShort(it.first) to it.second.toFloat() })
                }
            }
            if (HealthMetric.SLEEP in ui.access) item {
                SectionCard("Сон, часов (7 ночей)") {
                    BarChart(
                        ui.sleepHistory.map { Fmt.dowShort(it.nightDate) to it.minutes / 60f },
                        barColor = MaterialTheme.colorScheme.secondary
                    )
                }
            }
            if (HealthMetric.EXERCISE in ui.access) item {
                SectionCard("Тренировки в Health Connect (30 дней)") {
                    if (ui.workoutsFailed) Text("Не удалось прочитать занятия. Повтори обновление.")
                    else if (ui.workouts.isEmpty()) {
                        Text(
                            "Нет записанных сессий. Запусти силовую или кардио на часах — запись появится здесь.",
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
                    "1. Сопряги часы с телефоном через Galaxy Wearable. Установи FitPulse из одной сборки на телефон и часы.",
                    fontSize = 13.sp
                )
                Text(
                    "2. Открой FitPulse на часах и разреши доступ к датчикам и активности.",
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
                Text(
                    "3. Для экспорта нажми «Разрешить запись». Если диалог не открылся, выбери «Настройки Health Connect» → «Разрешения для приложений» → FitPulse.",
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
                Text(
                    "4. Запусти занятие на телефоне. После завершения проверь статус в «Истории».",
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
