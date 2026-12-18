package com.aismart.summarypro

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.padding
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.aismart.summarypro.ui.*

private data class NavTab(val route: String, val label: String, val icon: ImageVector)

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private val pendingRoute = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingRoute.value = intent?.getStringExtra("route")
        setContent {
            AppTheme {
                val askNotif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refreshPermissions() }
                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= 33) askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                Root(vm, pendingRoute)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingRoute.value = intent.getStringExtra("route")
    }

    override fun onResume() {
        super.onResume()
        vm.refreshPermissions()
        vm.refreshDay()
        vm.checkAi(force = false)
    }
}

@Composable
private fun Root(vm: MainViewModel, pendingRoute: MutableState<String?>) {
    val nav = rememberNavController()
    // V2.0: Home, Inbox, AI Assistant, Reminder, More
    val tabs = listOf(
        NavTab("home", "หน้าแรก", Icons.Outlined.Home),
        NavTab("inbox", "Inbox", Icons.Outlined.Inbox),
        NavTab("assistant", "AI Assistant", Icons.Outlined.AutoAwesome),
        NavTab("reminders", "Reminder", Icons.Outlined.Alarm),
        NavTab("more", "เพิ่มเติม", Icons.Outlined.GridView)
    )
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route

    fun go(r: String) {
        nav.navigate(r) {
            if (tabs.any { it.route == r }) {
                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                restoreState = true
            }
            launchSingleTop = true
        }
    }

    LaunchedEffect(pendingRoute.value) {
        pendingRoute.value?.let { go(it); pendingRoute.value = null }
    }

    Scaffold(
        containerColor = Bg,
        bottomBar = {
            if (route == null || tabs.any { it.route == route }) {
                NavigationBar(containerColor = Surface1) {
                    tabs.forEach { t ->
                        NavigationBarItem(
                            selected = route == t.route,
                            onClick = { go(t.route) },
                            icon = { Icon(t.icon, t.label) },
                            label = { Text(t.label, maxLines = 1, fontSize = 11.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Purple, selectedTextColor = Purple,
                                indicatorColor = Purple.copy(alpha = 0.2f),
                                unselectedIconColor = Muted, unselectedTextColor = Muted
                            )
                        )
                    }
                }
            }
        }
    ) { pad ->
        NavHost(
            nav, startDestination = "home", modifier = Modifier.padding(pad),
            enterTransition = { fadeIn(tween(220)) + slideInHorizontally(tween(240)) { it / 12 } },
            exitTransition = { fadeOut(tween(160)) },
            popEnterTransition = { fadeIn(tween(220)) + slideInHorizontally(tween(240)) { -it / 12 } },
            popExitTransition = { fadeOut(tween(160)) + slideOutHorizontally(tween(200)) { it / 12 } }
        ) {
            composable("home") { HomeScreen(vm, ::go) }
            composable("inbox") { InboxScreen(vm) { go("search") } }
            composable("assistant") { ChatScreen(vm, ::go) }
            composable("reminders") { ReminderScreen(vm) }
            composable("briefing") { BriefingScreen(vm) { nav.popBackStack() } }
            composable("analytics") { AnalyticsScreen(vm) { nav.popBackStack() } }
            composable("search") { SearchScreen(vm, { nav.popBackStack() }, ::go) }
            composable("history") { HistoryScreen(vm) { nav.popBackStack() } }
            composable("notif") { NotifScreen(vm) { nav.popBackStack() } }
            composable("ai") { AiConfigScreen(vm) { nav.popBackStack() } }
            composable("more") { MoreScreen(::go) }
            composable("popup") { PopupCustomScreen(vm) { nav.popBackStack() } }
            composable("settings") { GeneralSettingsScreen(vm) { nav.popBackStack() } }
            composable("privacy") { PrivacyScreen(vm) { nav.popBackStack() } }
        }
    }
}
