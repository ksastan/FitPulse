package com.fitpulse.app

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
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
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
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

    private fun requestAccess() {
        val missing = vm.healthUi.value.access.missing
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
                    onLaunchHealthPermissions = ::requestAccess,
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
private fun FitPulseApp(
    vm: AppViewModel,
    onLaunchHealthPermissions: () -> Unit,
    onOpenHealthSettings: () -> Unit
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val current = backStack?.destination?.route

    Scaffold(
        topBar = {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
                .statusBarsPadding().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Мой зал", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("программа · журнал · прогресс", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = {
                    if (current == "watch") navController.popBackStack()
                    else navController.navigate("watch") { launchSingleTop = true }
                }) {
                    Icon(Icons.Outlined.Watch, null)
                    Text(if (current == "watch") "Назад" else "Часы")
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = androidx.compose.ui.graphics.Color(0xFF151B23)) {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = current == tab.route,
                        onClick = {
                            // Close the transient screen before Navigation saves a tab stack.
                            if (current == "watch") navController.popBackStack()
                            if (navController.currentDestination?.route != tab.route) navController.navigate(tab.route) {
                                popUpTo(navController.graph.startDestinationId) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label, fontSize = 10.sp, maxLines = 1) }
                    )
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = "plan",
            modifier = Modifier.padding(padding)
        ) {
            composable("plan") {
                PlanScreen(
                    vm = vm,
                    onStartWorkout = {
                        navController.navigate("workout") { launchSingleTop = true }
                    }
                )
            }
            composable("workout") { WorkoutScreen(vm) }
            composable("progress") { ProgressScreen(vm) }
            composable("history") { ProgressScreen(vm, history = true) }
            composable("watch") { WatchScreen(vm, onLaunchHealthPermissions, onOpenHealthSettings) }
            composable("ai") { AiScreen(vm) }
        }
    }
}
