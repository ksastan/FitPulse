package com.fitpulse.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitpulse.app.vm.AppViewModel
import com.fitpulse.link.Phase
import com.fitpulse.link.WorkoutTimer

@Composable
fun TrainingTimer(
    workout: AppViewModel.WorkoutState, now: Long, compact: Boolean,
    onSkip: () -> Unit, onReconnect: () -> Unit
) {
    val timer = workout.timer
    val isSet = timer.phase == Phase.SET
    val accent = if (isSet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
    val view = LocalView.current
    // Do not hold the screen indefinitely if the phone is set down without a watch.
    if (timer.elapsed(now) < 600) DisposableEffect(view) {
        val old = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = old }
    }
    val ex = workout.activeIndex?.let { workout.exercises.getOrNull(it) }
    val title = when {
        isSet -> "Время подхода"
        !timer.timedRest -> "Время отдыха"
        timer.elapsed(now) > timer.targetSec -> "Сверх плана"
        else -> "Осталось отдыхать"
    }
    val panel = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
        .clip(RoundedCornerShape(18.dp)).background(accent.copy(alpha = 0.12f))
    Column(panel.padding(horizontal = 14.dp, vertical = if (compact) 2.dp else 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (isSet) Icons.Outlined.Timer else Icons.Outlined.HourglassEmpty, null,
                tint = accent, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(6.dp))
            Text(title, Modifier.weight(1f), color = accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            if (workout.currentHr == null) {
                TextButton(onClick = onReconnect, modifier = Modifier.height(36.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("♥ —  Подключить", color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
                }
            } else {
                Icon(Icons.Filled.Favorite, "Пульс", tint = Color(0xFFFF8892), modifier = Modifier.size(17.dp))
                Text(" ${workout.currentHr}", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(" уд/мин", fontSize = 12.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val text = timer.display(now)
            val fontSize = when {
                compact -> 30
                text.length > 5 -> 40
                else -> 48
            }
            Text(text, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                fontSize = (fontSize / LocalDensity.current.fontScale.coerceAtLeast(1f)).sp,
                maxLines = 1, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(8.dp))
            if (isSet && ex != null) {
                Column(Modifier.weight(1f)) {
                    Text("Подход ${ex.logs.size + 1} из ${ex.setsTarget}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    if (!compact) Text(ex.name, fontSize = 13.sp, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Spacer(Modifier.weight(1f))
                FilledTonalButton(onClick = onSkip, enabled = !workout.saving,
                    contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Пропустить", fontSize = 13.sp) }
            }
        }
        timer.progress(now)?.let { progress ->
            LinearProgressIndicator(progress = { progress }, color = accent, trackColor = accent.copy(alpha = 0.2f),
                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).height(7.dp).clip(RoundedCornerShape(4.dp)))
        }
        if (!isSet && !compact) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Цель · пульс < ${WorkoutTimer.HR_TARGET}", fontSize = 13.sp)
            if (timer.timedRest) Text("${WorkoutTimer.clock(timer.elapsed(now))} из ${WorkoutTimer.clock(timer.targetSec)}",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun RestComplete(timer: WorkoutTimer, action: String, onClick: () -> Unit) {
    val palette = MaterialTheme.colorScheme
    Surface(color = palette.tertiary, contentColor = palette.onTertiary, shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            .semantics { liveRegion = LiveRegionMode.Assertive }) {
        Row(Modifier.padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.CheckCircle, null, Modifier.size(28.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("Отдых завершён", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Пульс ${timer.readyBpm} < ${WorkoutTimer.HR_TARGET} уд/мин", fontSize = 14.sp)
                Text("Пауза ${timer.display(timer.changedAt)}", fontSize = 13.sp)
            }
            TextButton(onClick = onClick, colors = ButtonDefaults.textButtonColors(contentColor = palette.onTertiary)) {
                Text(action, fontWeight = FontWeight.Bold)
            }
        }
    }
}
