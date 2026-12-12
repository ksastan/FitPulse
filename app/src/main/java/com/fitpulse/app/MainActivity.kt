package com.fitpulse.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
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
import com.fitpulse.app.health.HealthConnectManager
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
            vm.refreshHealth()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FitPulseTheme {
                FitPulseApp(
                    vm = vm,
                    onLaunchHealthPermissions = {
                        healthPermissionsLauncher.launch(HealthConnectManager.PERMISSIONS)
                    }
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
    Tab("watch", "Часы", Icons.Outlined.Watch),
    Tab("ai", "ИИ", Icons.Outlined.AutoAwesome)
)

@Composable
private fun FitPulseApp(vm: AppViewModel, onLaunchHealthPermissions: () -> Unit) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val current = backStack?.destination?.route

    Scaffold(
        bottomBar = {
            NavigationBar {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = current == tab.route,
                        onClick = {
                            navController.navigate(tab.route) {
                                popUpTo(navController.graph.startDestinationId) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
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
            composable("watch") { WatchScreen(vm, onLaunchHealthPermissions) }
            composable("ai") { AiScreen(vm) }
        }
    }
}
