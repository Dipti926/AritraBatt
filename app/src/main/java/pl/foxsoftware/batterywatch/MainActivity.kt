package pl.foxsoftware.batterywatch

import android.app.WallpaperManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import pl.foxsoftware.batterywatch.charging.ChargingMonitorService
import pl.foxsoftware.batterywatch.charging.ChargingTrigger
import pl.foxsoftware.batterywatch.data.HistoryWorker
import pl.foxsoftware.batterywatch.data.PermissionStatus
import pl.foxsoftware.batterywatch.domain.FixAction
import pl.foxsoftware.batterywatch.ui.BatteryWatchTheme
import pl.foxsoftware.batterywatch.ui.ChargingScreen
import pl.foxsoftware.batterywatch.ui.ConfirmDialog
import pl.foxsoftware.batterywatch.ui.HealthScreen
import pl.foxsoftware.batterywatch.ui.InfoScreen
import pl.foxsoftware.batterywatch.ui.LocalBatteryTokens
import pl.foxsoftware.batterywatch.ui.MainViewModel
import pl.foxsoftware.batterywatch.ui.Motion
import pl.foxsoftware.batterywatch.ui.MotionPages
import pl.foxsoftware.batterywatch.ui.SettingsScreen
import pl.foxsoftware.batterywatch.ui.ShizukuState
import pl.foxsoftware.batterywatch.ui.UsageScreen
import pl.foxsoftware.batterywatch.ui.WallpaperPaletteReader
import pl.foxsoftware.batterywatch.widgets.WidgetUpdater
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()
    private val shizukuListener = Shizuku.OnRequestPermissionResultListener { _, _ -> vm.onShizukuResult() }
    private val wallpaperVersion = MutableStateFlow(0)
    private var lastWallpaperSig: Int = 0

    private val wallpaperListener = WallpaperManager.OnColorsChangedListener { _, which ->
        if ((which and WallpaperManager.FLAG_SYSTEM) != 0) {
            onWallpaperChanged()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        HistoryWorker.schedule(this)
        ChargingMonitorService.createChannels(this)
        pl.foxsoftware.batterywatch.doze.DozeNotifier.createChannels(this)
        ChargingTrigger.arm(this)
        Shizuku.addRequestPermissionResultListener(shizukuListener)
        lastWallpaperSig = WallpaperPaletteReader.wallpaperSignature(this)
        runCatching {
            WallpaperManager.getInstance(this)
                .addOnColorsChangedListener(wallpaperListener, Handler(Looper.getMainLooper()))
        }
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            val themeMode by vm.themeMode.collectAsState()
            val wallVer by wallpaperVersion.collectAsState()
            BatteryWatchTheme(mode = themeMode, wallpaperVersion = wallVer) {
                val isDark = LocalBatteryTokens.current.isDark
                LaunchedEffect(isDark) {
                    val style = if (isDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
                App(vm, onCheckWallpaper = ::checkWallpaperSignature)
            }
        }
    }

    private fun onWallpaperChanged() {
        lastWallpaperSig = WallpaperPaletteReader.wallpaperSignature(this)
        wallpaperVersion.value += 1
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { WidgetUpdater.updateAll(applicationContext) }
        }
    }

    private fun checkWallpaperSignature() {
        val sig = WallpaperPaletteReader.wallpaperSignature(this)
        if (sig != lastWallpaperSig) {
            onWallpaperChanged()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        if (intent.hasExtra(EXTRA_TAB)) vm.requestTab(intent.getIntExtra(EXTRA_TAB, 0))
        if (intent.getBooleanExtra(EXTRA_START_CHARGING_MONITOR, false)) vm.startChargingMonitor()
        intent.removeExtra(EXTRA_START_CHARGING_MONITOR)
        intent.removeExtra(EXTRA_TAB)
    }

    companion object {
        const val EXTRA_TAB = "tab"
        const val EXTRA_START_CHARGING_MONITOR = "start_charging_monitor"
        /** Tab index for Health/Live in [Tab]. */
        const val TAB_LIVE = 0
        /** Tab index for Charging in [Tab]. */
        const val TAB_CHARGING = 1
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(shizukuListener)
        runCatching { WallpaperManager.getInstance(this).removeOnColorsChangedListener(wallpaperListener) }
        super.onDestroy()
    }
}

/** 5-tab Material 3 Expressive navigation: Health, Charging, Usage, Info, Settings. */
private enum class Tab(val label: Int, val icon: Int) {
    HEALTH(R.string.tab_health, R.drawable.ic_tab_health),
    CHARGING(R.string.tab_charging, R.drawable.ic_tab_charging),
    USAGE(R.string.tab_usage, R.drawable.ic_tab_usage),
    INFO(R.string.tab_info, R.drawable.ic_tab_info),
    SETTINGS(R.string.tab_settings, R.drawable.ic_tab_settings),
}

@Composable
private fun App(vm: MainViewModel, onCheckWallpaper: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<FixAction?>(null) }
    val permissions by vm.permissions.collectAsState()
    val shizuku by vm.shizuku.collectAsState()
    val message by vm.message.collectAsState()
    val tabRequest by vm.tabRequest.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val tokens = LocalBatteryTokens.current

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        onCheckWallpaper()
        vm.refreshStatus()
        vm.refreshTelemetry(probeSysfs = false)
    }
    LaunchedEffect(tabRequest) {
        tabRequest?.let {
            if (it in Tab.entries.indices) tab = it
            vm.consumeTabRequest()
        }
    }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.consumeMessage()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Column {
                HorizontalDivider(thickness = 1.dp, color = tokens.cardBorder.copy(alpha = 0.7f))
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    tonalElevation = 0.dp,
                ) {
                    Tab.entries.forEachIndexed { i, t ->
                        val selected = tab == i
                        NavigationBarItem(
                            selected = selected,
                            onClick = { tab = i },
                            icon = {
                                val scale by animateFloatAsState(if (selected) 1.12f else 1f, Motion.touch(), label = "tab_icon")
                                Icon(
                                    painterResource(t.icon),
                                    contentDescription = null,
                                    modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
                                )
                            },
                            label = {
                                Text(
                                    stringResource(t.label),
                                    maxLines = 1,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            AnimatedVisibility(!permissions.allAdbGranted && !shizuku.granted && tab != Tab.SETTINGS.ordinal) {
                PermissionBanner(permissions, shizuku, vm::grantPermissionsViaShizuku, vm::requestShizuku)
            }
            val onAction: (FixAction) -> Unit = { pending = it }
            MotionPages(Tab.entries[tab], index = { it.ordinal }, modifier = Modifier.fillMaxSize()) { current ->
                when (current) {
                    Tab.HEALTH -> HealthScreen(vm)
                    Tab.CHARGING -> ChargingScreen(vm)
                    Tab.USAGE -> UsageScreen(vm, onAction)
                    Tab.INFO -> InfoScreen(vm)
                    Tab.SETTINGS -> SettingsScreen(vm, onAction)
                }
            }
        }
    }
    ConfirmDialog(pending, onConfirm = { vm.run(it); pending = null }, onDismiss = { pending = null })
}

@Composable
private fun PermissionBanner(
    p: PermissionStatus,
    shizuku: ShizukuState,
    onGrantViaShizuku: () -> Unit,
    onRequestShizuku: () -> Unit,
) {
    val ctx = LocalContext.current
    val pkg = ctx.packageName
    val commands = buildList {
        if (!p.dump) add("adb shell pm grant $pkg android.permission.DUMP")
        if (!p.batteryStats) add("adb shell pm grant $pkg android.permission.BATTERY_STATS")
        if (!p.writeSecureSettings) add("adb shell pm grant $pkg android.permission.WRITE_SECURE_SETTINGS")
        if (!p.usageStats) {
            add("adb shell pm grant $pkg android.permission.PACKAGE_USAGE_STATS")
            add("adb shell appops set $pkg GET_USAGE_STATS allow")
        }
        if (!p.writeSettings) add("adb shell appops set $pkg WRITE_SETTINGS allow")
    }.joinToString("\n")
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(stringResource(R.string.perm_missing_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.perm_missing_text), style = MaterialTheme.typography.bodySmall)
            when {
                shizuku.granted -> Button(
                    onClick = onGrantViaShizuku,
                    modifier = Modifier.padding(top = 8.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Text(stringResource(R.string.perm_grant_shizuku))
                }
                shizuku.running -> TextButton(onClick = onRequestShizuku) { Text(stringResource(R.string.perm_allow_shizuku)) }
                else -> Text(
                    stringResource(R.string.perm_no_computer),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            TextButton(onClick = {
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("adb", commands))
            }) { Text(stringResource(R.string.perm_copy_adb)) }
        }
    }
}
