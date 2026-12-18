package com.fitpulse.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitpulse.app.Fmt
import com.fitpulse.app.data.*
import java.time.LocalDate

@Composable
internal fun MuscleMap(completed: List<MuscleWork>, plan: List<MuscleWork>, today: LocalDate,
                       externalStrength: Int, back: () -> Unit) {
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val start = if (mode == 1) today.minusDays(6) else Schedule.week(today)
    val end = if (mode == 2) start.plusDays(6) else today
    val work = if (mode == 2) plan else completed
    val report = remember(work, start, end) { muscleReport(work, start, end) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        .padding(bottom = 28.dp)) {
        TextButton(onClick = back) { Text("← Сегодня") }
        Text("Карта мышц", fontWeight = FontWeight.Bold, fontSize = 22.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Неделя", "7 дней", "По плану").forEachIndexed { index, text ->
                FilterChip(selected = mode == index, onClick = { mode = index }, label = { Text(text) })
            }
        }
        Hint("${Fmt.dateShort(start)} – ${Fmt.dateShort(end)} · " +
            if (mode == 2) "План · ${report.total} подх." else "Выполнено · ${report.total} подх.")
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            Body(report, front = true)
            Body(report, front = false)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("Нет", "1 день", "2+ дня").forEachIndexed { count, text ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).background(dayColor(count), RoundedCornerShape(4.dp)))
                    Text(text, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Hint("Цвет показывает дни прямой нагрузки. Выбери группу, чтобы увидеть упражнения и динамику.")
        if (mode != 2 && report.total == 0) Hint("За этот период в журнале нет завершённых рабочих подходов.")
        if (mode == 0 && externalStrength > 0) Hint("Силовые из Health Connect без групп мышц · $externalStrength")
        if (report.unknown > 0) Hint("Без группы · ${report.unknown}. Уточни группу в истории тренировки.")
        SectionCard("Рабочие подходы") {
            Row(Modifier.fillMaxWidth()) {
                Box(Modifier.weight(1f)) { Hint("Группа") }
                Hint("Дни      Прямые     Косв.")
            }
            report.rows.forEach { row ->
                val expanded = selected == row.group
                HorizontalDivider(Modifier.padding(top = 5.dp))
                Row(Modifier.fillMaxWidth().clickable { selected = if (expanded) null else row.group }
                    .heightIn(min = 45.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(dayColor(row.days.size), RoundedCornerShape(4.dp)))
                    Text(row.group, Modifier.weight(1f).padding(start = 7.dp), fontWeight = FontWeight.Medium)
                    Text(row.days.size.toString(), Modifier.width(55.dp))
                    Text(row.sets.toString(), Modifier.width(70.dp), fontWeight = FontWeight.Bold)
                    Text("${row.indirect}  ${if (expanded) "−" else "+"}", Modifier.width(44.dp))
                }
                if (expanded) {
                    if (row.days.isEmpty()) Hint("Нет прямой нагрузки.")
                    for (day in row.days) {
                        Text("${Fmt.dowShort(day)} · ${Fmt.dateShort(day)}", color = DayColors.cardio, fontSize = 14.sp)
                        row.primary.filter { it.date == day }.groupBy { it.name }.forEach { (name, rows) ->
                            Hint("$name · ${rows.sumOf { it.sets }} подх.")
                        }
                    }
                    if (mode != 2) {
                        Text(if (mode == 0) "По неделям · текущая справа" else "По 7 дней · последние справа",
                            fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                        val peak = row.trend.max().coerceAtLeast(1)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Bottom) {
                            row.trend.forEachIndexed { i, n ->
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(n.toString(), fontSize = 13.sp)
                                    Box(Modifier.fillMaxWidth().height((2 + 38 * n / peak).dp)
                                        .background(if (i == 3) DayColors.gym else DayColors.cardio, RoundedCornerShape(3.dp)))
                                    Hint(Fmt.dateShort(start.minusWeeks(3L - i)))
                                }
                            }
                        }
                    }
                }
            }
        }
        Hint("Косвенные подходы — примерная вспомогательная работа в известных жимах и тягах. Они не входят в сумму прямых подходов. Отметить разминку можно в «История → Изменить».")
    }
}

private fun dayColor(days: Int) = when (days) {
    0 -> Color(0xFF48566C)
    1 -> DayColors.cardio
    else -> DayColors.rest
}

// One half of the silhouette, mirrored around the vertical axis. The table is
// the accessible representation and keeps exact counts independent of color.
private val outline = listOf(
    "" to "M0 2 C13 2 14 13 10 23 L7 29 L7 35 L21 40 L32 47 L30 71 L21 91 L19 108 L25 132 L0 146 Z",
    "" to "M0 121 L26 119 L29 149 L22 181 L23 205 L17 232 L23 241 L20 245 L7 245 L6 225 L5 192 L1 155 Z",
    "" to "M22 44 Q36 40 39 61 L44 87 L51 110 L55 128 L51 139 L46 137 L43 121 L32 99 L23 73 Z",
    "Плечи" to "M21 43 Q38 41 38 62 L30 59 Z",
    "Руки" to "M30 61 L38 65 L43 87 L39 94 L32 86 L27 71 Z",
    "Руки" to "M34 92 L39 96 L44 90 Q50 100 50 117 L45 118 Z",
    "Ноги" to "M2 142 L24 122 Q32 142 21 175 L14 181 L7 176 Z",
    "Ноги" to "M7 186 L14 189 L21 184 Q25 204 16 226 L10 225 Z"
)
private val chest = listOf(
    "Грудь" to "M1 47 Q12 42 21 46 L28 61 Q20 73 1 68 Z",
    "Пресс" to "M1 72 L15 73 L14 83 L1 83 Z M1 85 L14 85 L13 95 L1 95 Z M1 97 L13 97 L11 110 L1 117 Z",
    "Пресс" to "M17 74 L24 69 L17 106 L15 97 Z"
)
private val back = listOf(
    "Спина" to "M1 36 L18 42 L11 53 L1 64 Z M1 68 L20 45 L28 61 L22 82 L13 94 L1 102 Z",
    "Спина" to "M1 105 L17 96 L17 111 L1 121 Z",
    "Ноги" to "M1 124 L19 113 L24 120 Q21 140 1 139 Z"
)

@Composable
private fun Body(report: MuscleReport, front: Boolean) {
    val regions = remember(front) {
        (outline + if (front) chest else back).map { (group, path) ->
            group to PathParser().parsePathString(path).toPath()
        }
    }
    val colors = report.rows.associate { it.group to dayColor(it.days.size) }
    Canvas(Modifier.size(116.dp, 194.dp).semantics {
        contentDescription = if (front) "Вид спереди" else "Вид со спины"
    }) {
        val scale = minOf(size.width / 112f, size.height / 248f)
        for (side in listOf(1f, -1f)) {
            withTransform({
                translate(size.width / 2f, 0f)
                scale(scale * side, scale, Offset.Zero)
            }) {
                for ((group, path) in regions) drawPath(path, colors[group] ?: Color(0xFF293345))
            }
        }
    }
}
