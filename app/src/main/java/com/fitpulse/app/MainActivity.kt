package com.fitpulse.app

import com.fitpulse.link.Phase
import com.fitpulse.app.ui.RestComplete
import androidx.compose.runtime.collectAsState

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import com.fitpulse.app.health.HealthExport
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.HealthConnectClient
import com.fitpulse.app.ui.AiScreen
import com.fitpulse.app.ui.FitPulseTheme
import com.fitpulse.app.ui.PlanScreen
import com.fitpulse.app.ui.ProgressScreen
import com.fitpulse.app.ui.WatchScreen
import com.fitpulse.app.ui.WorkoutScreen
import com.fitpulse.app.vm.AppViewModel

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    /** Запрос разрешений Health Connect (пульс, шаги, калории, сон, тренировки). */
    private val healthPermissionsLauncher =
        registerForActivityResult(PermissionController.createRequestPermissionResultContract()) {
            vm.permissionResult(it)
        }

    private fun requestAccess(write: Boolean = false) {
        val access = vm.healthUi.value.access
        val missing = if (write) HealthExport.permissions - access.granted else access.missing
        if (missing.isEmpty()) return
        try {
            healthPermissionsLauncher.launch(missing)
        } catch (_: ActivityNotFoundException) {
            vm.healthLaunchFailed("Android не нашёл окно разрешений. Проверь настройки Health Connect.")
        } catch (_: SecurityException) {
            vm.healthLaunchFailed("Android отклонил запрос. Проверь доступ для FitPulse в Health Connect.")
        }
    }

    private fun openHealthSettings() {
        val intents = buildList {
            if (Build.VERSION.SDK_INT >= 34) {
                add(Intent(android.health.connect.HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS)
                    .putExtra(Intent.EXTRA_PACKAGE_NAME, packageName))
            }
            add(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
        }
        for (intent in intents) {
            try {
                startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
                continue
            } catch (_: SecurityException) {
                continue
            }
        }
        vm.healthLaunchFailed("Найди Health Connect в настройках телефона и открой «Разрешения для приложений» → FitPulse.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FitPulseTheme {
                FitPulseApp(
                    vm = vm,
                    onLaunchHealthPermissions = { requestAccess() },
                    onLaunchExportPermissions = { requestAccess(true) },
                    onOpenHealthSettings = ::openHealthSettings
                )
            }
        }
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("plan", "План", Icons.Outlined.CalendarMonth),
    Tab("workout", "Тренировка", Icons.Outlined.FitnessCenter),
    Tab("progress", "Прогресс", Icons.Outlined.Insights),
    Tab("history", "История", Icons.Outlined.History),
    Tab("ai", "Анализ", Icons.Outlined.AutoAwesome)
)

@Composable
internal fun FitPulseApp(
    vm: AppViewModel,
    onLaunchHealthPermissions: () -> Unit,
    onLaunchExportPermissions: () -> Unit,
    onOpenHealthSettings: () -> Unit,
    initialTab: String = "plan"
) {
    // Tabs are peers. Neither a workout nor the watch screen belongs to the Plan back stack.
    var tabRoute by rememberSaveable { mutableStateOf(initialTab) }
    var watch by rememberSaveable { mutableStateOf(false) }
    val state = rememberSaveableStateHolder()
    BackHandler(enabled = watch || tabRoute != "plan") {
        if (watch) watch = false else tabRoute = "plan"
    }

    Scaffold(
        topBar = {
            Column(Modifier.statusBarsPadding()) {
                AppHeader(watch) { watch = !watch }
                if (watch || tabRoute != "workout") {
                    val current by vm.workout.collectAsState()
                    current?.timer?.takeIf { it.phase == Phase.READY }?.let {
                        RestComplete(it, "К занятию") {
                            watch = false
                            tabRoute = "workout"
                        }
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = androidx.compose.ui.graphics.Color(0xFF151B23)) {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = !watch && tabRoute == tab.route,
                        onClick = {
                            watch = false
                            tabRoute = tab.route
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label, fontSize = 10.sp, maxLines = 1) }
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding)) {
            val route = if (watch) "watch" else tabRoute
            state.SaveableStateProvider(route) {
                when (route) {
                    "plan" -> PlanScreen(vm) { tabRoute = "workout" }
                    "workout" -> WorkoutScreen(vm)
                    "progress" -> ProgressScreen(vm)
                    "history" -> ProgressScreen(vm, history = true)
                    "watch" -> WatchScreen(vm, onLaunchHealthPermissions, onLaunchExportPermissions, onOpenHealthSettings)
                    "ai" -> AiScreen(vm)
                }
            }
        }
    }
}

@Composable
private fun AppHeader(watch: Boolean, toggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
        .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Мой зал", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text("программа · журнал · прогресс", fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = toggle) {
            Icon(Icons.Outlined.Watch, null)
            Text(if (watch) "Назад" else "Часы")
        }
    }
}
