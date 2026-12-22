package com.aismart.summarypro

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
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
import com.aismart.summarypro.theme.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.navigation.NavGraphBuilder

private data class NavTab(val route: String, val label: String, val icon: ImageVector)

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private val pendingRoute = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // เปิดหน้าตาม Intent เฉพาะครั้งแรก ไม่ทำซ้ำเมื่อหมุนจอ
        if (savedInstanceState == null) pendingRoute.value = intent?.getStringExtra("route")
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

    override fun onStop() {
        super.onStop()
        // ยังไม่มี Foreground Service: หยุดเพลงเมื่อออกจากแอป (ไม่หยุดตอนหมุนจอ)
        if (!isChangingConfigurations) com.aismart.summarypro.ui.Music.pause()
    }

    override fun onResume() {
        super.onResume()
        ThemeRuntime.refreshSystem(this)
        ThemeRuntime.markResumed()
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

    val bgSlot = when (route) {
        "home", "analytics", "briefing" -> ImageSlot.DASHBOARD_BG
        "more", "settings", "popup", "privacy", "ai", "notif", "studio" -> ImageSlot.SETTINGS_BG
        else -> ImageSlot.MAIN_BG
    }
    val parallax = remember { ParallaxConnection() }
    LaunchedEffect(route) { ThemeRuntime.parallaxY = 0f }

    CompositionLocalProvider(LocalBgSlot provides bgSlot) {
    Box(Modifier.fillMaxSize()) {
    ThemedBackground(bgSlot)
    Scaffold(
        containerColor = Color.Transparent,
        contentColor = TextMain,
        bottomBar = {
            if (route == null || tabs.any { it.route == route }) {
                Column {
                com.aismart.summarypro.ui.MiniPlayer { go("music") }
                NavigationBar(containerColor = Surface1.copy(alpha = 0.94f)) {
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
        }
    ) { pad ->
        NavHost(
            nav, startDestination = "home",
            modifier = Modifier.padding(pad).nestedScroll(parallax),
            enterTransition = { Motion.enter() },
            exitTransition = { Motion.exit() },
            popEnterTransition = { Motion.popEnter() },
            popExitTransition = { Motion.popExit() }
        ) {
            page("home") { HomeScreen(vm, ::go) }
            page("inbox") { InboxScreen(vm) { go("search") } }
            page("assistant") { ChatScreen(vm, ::go) }
            page("voice") { VoiceScreen(vm, ::go, { nav.popBackStack() }) }
            page("reminders") { ReminderScreen(vm) }
            page("briefing") { BriefingScreen(vm) { nav.popBackStack() } }
            page("analytics") { AnalyticsScreen(vm) { nav.popBackStack() } }
            page("search") { SearchScreen(vm, { nav.popBackStack() }, ::go) }
            page("history") { HistoryScreen(vm) { nav.popBackStack() } }
            page("notif") { NotifScreen(vm) { nav.popBackStack() } }
            page("ai") { AiConfigScreen(vm) { nav.popBackStack() } }
            page("more") { MoreScreen(::go) }
            page("popup") { PopupCustomScreen(vm, ::go) { nav.popBackStack() } }
            page("settings") { GeneralSettingsScreen(vm) { nav.popBackStack() } }
            page("studio") { StudioScreen(vm) { nav.popBackStack() } }
            page("myai") { com.aismart.summarypro.ui.MyAiScreen { go("voice") } }
            page("seasonal") { com.aismart.summarypro.ui.SeasonalScreen { nav.popBackStack() } }
            page("music") { com.aismart.summarypro.ui.MusicScreen { nav.popBackStack() } }
            page("privacy") { PrivacyScreen(vm) { nav.popBackStack() } }
        }
    }
    com.aismart.summarypro.ui.SeasonalOverlay(route)
    ThemeSwitchVeil()
    }
    }
}

/**
 * หน้าจอกว้าง (แท็บเล็ต/จอพับ/แนวนอน): จำกัดความกว้างเนื้อหาไม่เกิน 720dp และจัดกลาง
 * ไม่ต้องแก้ทีละหน้า — จอโทรศัพท์ปกติไม่ได้รับผลกระทบ
 */
private fun NavGraphBuilder.page(route: String, content: @Composable () -> Unit) {
    composable(route) {
        PageFx {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.fillMaxHeight().widthIn(max = 720.dp)) { content() }
            }
        }
    }
}
