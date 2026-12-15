package com.quicktune

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.quicktune.ui.theme.QuickTuneTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            QuickTuneTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    SettingsScreen(modifier = Modifier.padding(innerPadding))
                }
            }
        }
    }
}

/** 设置页当前看到的状态（权限、开关、服务） */
private data class UiState(
    val overlay: Boolean = false,
    val writeSettings: Boolean = false,
    val notifications: Boolean = true,
    val batteryFree: Boolean = false,
    val autoStart: Boolean = true,
    val autoHide: Boolean = true,
    val serviceRunning: Boolean = false,
)

private fun readState(context: Context): UiState {
    val notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    return UiState(
        overlay = Settings.canDrawOverlays(context),
        writeSettings = Settings.System.canWrite(context),
        notifications = notifications,
        batteryFree = powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false,
        autoStart = Prefs.autoStart(context),
        autoHide = Prefs.autoHideOnRelease(context),
        serviceRunning = PanelService.isRunning,
    )
}

@Composable
private fun SettingsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var state by remember { mutableStateOf(readState(context)) }

    // 权限页会跳到系统设置，回来时状态可能变了，所以在页面存活期间轮询刷新
    LaunchedEffect(Unit) {
        while (true) {
            delay(1200)
            state = readState(context)
        }
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        state = readState(context)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = context.getString(R.string.app_name),
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = context.getString(R.string.settings_intro),
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // ---- 权限 ----
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("需要的权限", fontWeight = FontWeight.SemiBold)
                PermissionRow(
                    title = "显示在其他应用上层（悬浮窗）",
                    granted = state.overlay,
                    subtitle = "弹出滑块必需，没有它就没有界面",
                    onAction = { openOverlaySettings(context) }
                )
                HorizontalDivider()
                PermissionRow(
                    title = "修改系统设置",
                    granted = state.writeSettings,
                    subtitle = "用来调屏幕亮度；不给的话只能调音量",
                    onAction = { openWriteSettings(context) }
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    HorizontalDivider()
                    PermissionRow(
                        title = "通知权限",
                        granted = state.notifications,
                        subtitle = "显示常驻通知和提示",
                        onAction = {
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    )
                }
                HorizontalDivider()
                PermissionRow(
                    title = "后台不受限制（电池优化）",
                    granted = state.batteryFree,
                    subtitle = "防止系统把常驻服务清掉，保证随时能弹出",
                    onAction = { requestIgnoreBatteryOptimization(context) }
                )
            }
        }

        // ---- 行为设置 ----
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("设置", fontWeight = FontWeight.SemiBold)
                ToggleRow(
                    title = "开机自启动 / 后台常驻",
                    subtitle = "关掉后：重启手机不再自动恢复，面板收起后服务也不再驻留",
                    checked = state.autoStart,
                    onCheckedChange = { checked ->
                        Prefs.setAutoStart(context, checked)
                        if (checked) {
                            PanelService.startResident(context)
                        } else {
                            PanelService.stop(context)
                        }
                        state = readState(context)
                    }
                )
                HorizontalDivider()
                ToggleRow(
                    title = "松手后自动收起",
                    subtitle = "开着：滑块松手就消失；关掉：需要点一下滑块外的空白处才消失",
                    checked = state.autoHide,
                    onCheckedChange = { checked ->
                        Prefs.setAutoHideOnRelease(context, checked)
                        state = readState(context)
                    }
                )
            }
        }

        // ---- 状态 ----
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("状态", fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (state.serviceRunning) "常驻服务：运行中" else "常驻服务：未运行",
                    fontSize = 14.sp,
                    color = if (state.serviceRunning) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                )
                Button(onClick = { PanelService.show(context) }) {
                    Text("立即弹出一次滑块")
                }
                if (!state.overlay) {
                    Text(
                        text = "还没有给悬浮窗权限，点了也不会弹出面板。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        Text(
            text = context.getString(R.string.settings_footer),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    subtitle: String,
    onAction: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp)
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (granted) "已授权" else "未授权",
                fontSize = 12.sp,
                color = if (granted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                }
            )
        }
        if (granted) {
            Text(
                text = "✓",
                fontSize = 18.sp,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp)
            )
        } else {
            TextButton(onClick = onAction) { Text("去开启") }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp)
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun openOverlaySettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (e: Exception) {
        // 个别机型没有这个页面，退回列表页
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

private fun openWriteSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_MANAGE_WRITE_SETTINGS,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

private fun requestIgnoreBatteryOptimization(context: Context) {
    val direct = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(direct) }.onFailure {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}