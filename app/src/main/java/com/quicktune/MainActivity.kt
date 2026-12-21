package com.quicktune

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.quicktune.ui.theme.QuickTuneTheme
import com.quicktune.ui.theme.THEME_PRESETS
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SHOW_DISCLAIMER = "show_disclaimer"
        const val ACTION_CLOSE_SETTINGS = "com.quicktune.action.CLOSE_SETTINGS"

        /**
         * 兜底时间戳：入口（图标 / 磁贴 / 常驻通知）弹出面板时记录当前时刻（uptimeMillis）。
         * 即使广播没收到（例如进程被回收后任务被还原），2 秒内被还原出来的设置页也会自己关掉。
         * 面板里点设置齿轮时会先把它清零，避免误伤正常打开设置页。
         */
        @Volatile
        var panelEntryAt: Long = 0L

        const val PANEL_ENTRY_WINDOW_MS = 2000L
    }

    /** 从桌面图标/磁贴进入时会广播这个动作，让设置页自己退掉（避免"点图标却看到设置页"） */
    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val showDisclaimer = intent?.getBooleanExtra(EXTRA_SHOW_DISCLAIMER, false) == true
        setContent {
            val context = LocalContext.current
            // v1.5：深色模式可以在设置里自选（只影响设置页，悬浮面板用自己设定的颜色）
            var themeMode by remember { mutableStateOf(Prefs.themeMode(context)) }
            // v1.10：主题配色（预设 / 自定义主色）
            var themePreset by remember { mutableStateOf(Prefs.themePreset(context)) }
            var themeCustom by remember { mutableStateOf(Prefs.themeCustomColor(context)) }
            val darkTheme = when (themeMode) {
                Prefs.THEME_DARK -> true
                Prefs.THEME_LIGHT -> false
                else -> isSystemInDarkTheme()
            }
            val seedColor: Int? = when (themePreset) {
                Prefs.THEME_PRESET_DEFAULT -> null
                Prefs.THEME_PRESET_CUSTOM -> themeCustom
                else -> THEME_PRESETS.firstOrNull { it.id == themePreset }?.seed
            }
            QuickTuneTheme(
                darkTheme = darkTheme,
                dynamicColor = seedColor == null,
                seedColor = seedColor
            ) {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    SettingsScreen(
                        showDisclaimerOnStart = showDisclaimer,
                        themeMode = themeMode,
                        themePreset = themePreset,
                        themeCustom = themeCustom,
                        onApplyTheme = { mode, preset, custom ->
                            Prefs.setThemeMode(context, mode)
                            Prefs.setThemePreset(context, preset)
                            Prefs.setThemeCustomColor(context, custom)
                            themeMode = mode
                            themePreset = preset
                            themeCustom = custom
                        },
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }

        // 接收器跟 Activity 生命周期走（onCreate → onDestroy），
        // 这样设置页退到后台时也收得到"关掉设置页"，不会被入口重新顶到前台。
        ContextCompat.registerReceiver(
            this,
            closeReceiver,
            IntentFilter(ACTION_CLOSE_SETTINGS),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onResume() {
        super.onResume()
        // 兜底：刚由入口弹出面板（进程被回收后任务被还原也会走到这里），设置页立刻自己关掉
        val since = android.os.SystemClock.uptimeMillis() - panelEntryAt
        if (panelEntryAt != 0L && since in 0 until PANEL_ENTRY_WINDOW_MS) {
            panelEntryAt = 0L
            finish()
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(closeReceiver) }
        super.onDestroy()
    }
}

/** 设置页当前看到的状态（权限、开关、服务） */
private data class UiState(
    val overlay: Boolean = false,
    val writeSettings: Boolean = false,
    /** WRITE_SECURE_SETTINGS（只能用 adb/Shizuku 授，切系统深色模式用） */
    val secureSettings: Boolean = false,
    /** Shizuku（可选：深色/护眼真开关） */
    val shizukuInstalled: Boolean = false,
    val shizukuRunning: Boolean = false,
    val shizukuGranted: Boolean = false,
    val notifications: Boolean = true,
    val batteryFree: Boolean = false,
    val autoStart: Boolean = true,
    val autoHide: Boolean = true,
    val animMode: String = Prefs.ANIM_DEFAULT,
    val serviceRunning: Boolean = false,
    val dimAlpha: Int = Prefs.DEFAULT_DIM_ALPHA,
    val cardColor: Int = Prefs.DEFAULT_CARD_COLOR,
    val cardAlpha: Int = Prefs.DEFAULT_CARD_ALPHA,
    /** 滑块右侧显示：不显示 / 百分比 / 原始数值 */
    val valueMode: String = Prefs.VALUE_DEFAULT,
    val showLabels: Boolean = false,
    val showIcons: Boolean = true,
    val showSystemVolumeUi: Boolean = false,
    /** 滑块颜色，[Prefs.SLIDER_AUTO] = 跟随面板自动 */
    val sliderColor: Int = Prefs.SLIDER_AUTO,
    val bottomGapAuto: Boolean = true,
    val bottomGapPx: Int = 90,
    val brightnessMin: Int = 0,
    val brightnessMax: Int = 255,
    val volumeMin: Int = 0,
    val volumeMax: Int = 150,
    val volumeSystemMax: Int = 150,
    /**
     * v1.6.1：四条音量流各自的范围（顺序同 [DeviceControls.VOLUME_STREAMS]）。
     * 以前这里只放媒体的 min/max，导致改铃声/闹钟/通话的值时 Compose 认为状态没变、
     * 不重组，滑块就"拖了不回弹也不显示新值"。放进 UiState 才会触发重组。
     */
    val volumeRanges: List<Pair<Int, Int>> = listOf(0 to 150, 0 to 15, 0 to 15, 0 to 15),
    /** 亮度/音量胶囊互换（true = 音量在上） */
    val swapSliders: Boolean = false,
    /** 亮度滑块 γ×100（100=线性；默认 34 贴合系统亮度条：中点≈亮度 35） */
    val brightnessGammaPct: Int = Prefs.DEFAULT_BRIGHT_GAMMA_PCT,
    /** v1.9：图标颜色(-1 自动)/图标大小/胶囊粗细/两个振动开关 */
    val iconColor: Int = Prefs.ICON_AUTO,
    val iconSizeDp: Int = Prefs.DEFAULT_ICON_SIZE_DP,
    val trackHeightDp: Int = Prefs.DEFAULT_TRACK_HEIGHT_DP,
    val hapticTap: Boolean = true,
    val hapticDrag: Boolean = true,
    /** v1.10 */
    val highlightColor: Int = Prefs.HIGHLIGHT_AUTO,
    val sliderMode: String = Prefs.SLIDER_DEFAULT,
    val relativeScalePct: Int = Prefs.RELATIVE_SCALE_DEFAULT,
    val tapThrough: Boolean = true,
    val blurLevel: Int = 0,
    val savedThemes: List<SavedTheme> = emptyList(),
    val themeMode: String = Prefs.THEME_DEFAULT,
) {
    val grantedCount: Int
        get() = listOf(overlay, writeSettings, secureSettings, notifications, batteryFree).count { it }
}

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
        secureSettings = DeviceControls.hasWriteSecureSettings(context),
        shizukuInstalled = ShizukuBridge.isInstalled(context),
        shizukuRunning = ShizukuBridge.isRunning(),
        shizukuGranted = ShizukuBridge.isGranted(),
        notifications = notifications,
        batteryFree = powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false,
        autoStart = Prefs.autoStart(context),
        autoHide = Prefs.autoHideOnRelease(context),
        animMode = Prefs.animMode(context),
        serviceRunning = PanelService.isRunning,
        dimAlpha = Prefs.dimAlpha(context),
        cardColor = Prefs.cardColor(context),
        cardAlpha = Prefs.cardAlpha(context),
        valueMode = Prefs.valueMode(context),
        showLabels = Prefs.showLabels(context),
        showIcons = Prefs.showIcons(context),
        showSystemVolumeUi = Prefs.showSystemVolumeUi(context),
        sliderColor = Prefs.sliderColor(context),
        bottomGapAuto = Prefs.bottomGapAuto(context),
        bottomGapPx = Prefs.bottomGapPx(context),
        brightnessMin = Prefs.brightnessMin(context),
        brightnessMax = Prefs.brightnessMax(context),
        volumeMin = DeviceControls.volumeRange(context)[0],
        volumeMax = DeviceControls.volumeRange(context)[1],
        volumeSystemMax = DeviceControls.maxVolume(context).coerceAtLeast(1),
        volumeRanges = DeviceControls.VOLUME_STREAMS.map { stream ->
            val range = DeviceControls.volumeRange(context, stream.stream)
            range[0] to range[1]
        },
        swapSliders = Prefs.swapSliders(context),
        brightnessGammaPct = Prefs.brightnessGammaPct(context),
        iconColor = Prefs.iconColor(context),
        iconSizeDp = Prefs.iconSizeDp(context),
        trackHeightDp = Prefs.trackHeightDp(context),
        hapticTap = Prefs.hapticTap(context),
        hapticDrag = Prefs.hapticDrag(context),
        highlightColor = Prefs.highlightColor(context),
        sliderMode = Prefs.sliderMode(context),
        relativeScalePct = Prefs.relativeScalePct(context),
        tapThrough = Prefs.tapThrough(context),
        blurLevel = Prefs.blurLevel(context),
        savedThemes = Prefs.savedThemes(context),
        themeMode = Prefs.themeMode(context),
    )
}

/** 数值显示三选一：内部值 + 显示名 + 说明 */
private val VALUE_OPTIONS = listOf(
    Triple(Prefs.VALUE_NONE, "不显示", "滑块右侧什么都不显示"),
    Triple(Prefs.VALUE_PERCENT, "显示百分比（默认）", "按设置里的范围内换算，例如 0–100%"),
    Triple(Prefs.VALUE_NUMBER, "显示数值", "直接显示原始数值：亮度 0–255、媒体音量 0–150 档，不带 %"),
)

/** 动画选项：内部值 + 显示名 + 说明 */
private val ANIM_OPTIONS = listOf(
    Triple(Prefs.ANIM_NONE, "无动画", "点一下立刻出现，收起也立刻消失"),
    Triple(Prefs.ANIM_FADE, "淡入淡出", "蒙层和面板一起渐显渐隐"),
    Triple(Prefs.ANIM_SLIDE, "底部上滑（默认）", "面板从屏幕底部滑上来，收起时滑回去"),
    Triple(Prefs.ANIM_SCALE, "缩放淡入", "面板由小放大并渐显"),
)

/** 深色模式三选一 */
private val THEME_OPTIONS = listOf(
    Triple(Prefs.THEME_SYSTEM, "跟随系统（默认）", "系统是深色就深色，否则浅色"),
    Triple(Prefs.THEME_LIGHT, "始终浅色", "设置页一直是浅色"),
    Triple(Prefs.THEME_DARK, "始终深色", "设置页一直是深色"),
)

/** 设置页的二级页面（v1.5 起：一级是目录，点进去才展开细节） */
private enum class SettingsPage(val title: String) {
    MAIN(""),
    PERMISSIONS("需要的权限"),
    VOLUME("音量"),
    APPEARANCE("外观"),
    RANGE("调节范围"),
    BEHAVIOR("行为与动画"),
    THEME("深色模式"),
    BACKUP("备份与恢复"),
    ABOUT("关于"),
}

@Composable
private fun SettingsScreen(
    showDisclaimerOnStart: Boolean,
    themeMode: String,
    themePreset: String,
    themeCustom: Int,
    onApplyTheme: (mode: String, preset: String, custom: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var state by remember { mutableStateOf(readState(context)) }
    var showDisclaimer by remember { mutableStateOf(showDisclaimerOnStart) }
    var page by remember { mutableStateOf(SettingsPage.MAIN) }
    // v1.5.1：目录的滚动位置提到这里保存，从二级页返回时不会跳回顶部
    val mainScroll = rememberScrollState()

    // 权限页会跳到系统设置，回来时状态可能变了，所以在页面存活期间轮询刷新
    LaunchedEffect(Unit) {
        while (true) {
            delay(1200)
            state = readState(context)
        }
    }

    // 系统返回键：在二级页时回到目录
    BackHandler(enabled = page != SettingsPage.MAIN) { page = SettingsPage.MAIN }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        state = readState(context)
    }

    // 导出备份：系统文件选择器里自己挑目录和文件名
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(Backup.MIME)
    ) { uri ->
        if (uri != null) {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(Backup.toJson(context).toByteArray())
                    out.flush()
                } ?: error("no stream")
                true
            }.getOrDefault(false)
            Toast.makeText(
                context,
                if (ok) "备份已导出" else "导出失败，换个位置再试",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    // 恢复备份：选之前导出的 JSON
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            }.getOrDefault("")
            val ok = Backup.applyJson(context, text)
            if (ok) state = readState(context)
            Toast.makeText(
                context,
                if (ok) "已恢复设置" else "这个文件读不出来，可能不是本软件的备份",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    // 免责声明做成整页（不用独立的 Dialog 窗口，个别 ROM 上 Dialog 会不显示）
    if (showDisclaimer) {
        DisclaimerPage(
            modifier = modifier,
            onConfirm = {
                Prefs.setDisclaimerAck(context, true)
                showDisclaimer = false
            }
        )
        return
    }

    val refresh = { state = readState(context) }

    if (page == SettingsPage.MAIN) {
        MainPage(
            context = context,
            state = state,
            modifier = modifier,
            scrollState = mainScroll,
            onOpen = { page = it },
        )
        return
    }

    // 二级页：统一「← 返回 + 标题」外壳
    // 每个二级页进来都从顶部开始（换页时把滚动位置归零）
    val subScroll = rememberScrollState()
    LaunchedEffect(page) { subScroll.scrollTo(0) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(subScroll)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { page = SettingsPage.MAIN }) {
                Text("← 返回", fontSize = 15.sp)
            }
            Text(
                text = page.title,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp)
            )
        }
        when (page) {
            SettingsPage.PERMISSIONS -> PermissionsContent(context, state, notificationPermission)
            SettingsPage.VOLUME -> VolumeContent(context, state, refresh)
            SettingsPage.APPEARANCE -> AppearanceContent(context, state, refresh)
            SettingsPage.RANGE -> RangeContent(context, state, refresh)
            SettingsPage.BEHAVIOR -> BehaviorContent(context, state, refresh)
            SettingsPage.THEME -> ThemeContent(
                context = context,
                state = state,
                themeMode = themeMode,
                themePreset = themePreset,
                themeCustom = themeCustom,
                onApplyTheme = onApplyTheme,
                refresh = refresh,
            )
            SettingsPage.BACKUP -> BackupContent(
                onExport = { exportLauncher.launch(Backup.defaultFileName()) },
                onImport = {
                    importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                }
            )
            SettingsPage.ABOUT -> AboutContent(onShowDisclaimer = { showDisclaimer = true })
            SettingsPage.MAIN -> Unit
        }
    }
}

// ---------------- 一级目录 ----------------

@Composable
private fun MainPage(
    context: Context,
    state: UiState,
    modifier: Modifier = Modifier,
    scrollState: ScrollState,
    onOpen: (SettingsPage) -> Unit,
) {
    val panelColorHex = String.format("#%06X", state.cardColor and 0xFFFFFF)
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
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

        // 状态
        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.serviceRunning) "常驻服务：运行中" else "常驻服务：未运行",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (state.serviceRunning) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                    )
                    Text(
                        text = if (state.overlay) {
                            "悬浮窗权限已授予，随时可弹出滑块"
                        } else {
                            "还没给悬浮窗权限，点了也不会弹出面板"
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(onClick = { PanelService.show(context) }) {
                    Text("弹一次")
                }
            }
        }

        NavRow(
            title = "需要的权限",
            subtitle = "${state.grantedCount}/5 已授权（悬浮窗 · 修改系统设置 · 写入安全设置 · 通知 · 电池优化）",
            onClick = { onOpen(SettingsPage.PERMISSIONS) }
        )
        NavRow(
            title = "音量",
            subtitle = "媒体 / 铃声 / 闹钟 / 通话 —— 面板上点图标切换；系统音量条开关",
            onClick = { onOpen(SettingsPage.VOLUME) }
        )
        NavRow(
            title = "外观",
            subtitle = "蒙层 ${state.dimAlpha} · 面板 $panelColorHex · 滑块 / 图标 / 数值显示 / 底部留白",
            onClick = { onOpen(SettingsPage.APPEARANCE) }
        )
        NavRow(
            title = "调节范围",
            subtitle = "亮度 ${state.brightnessMin}–${state.brightnessMax} · 媒体音量 ${state.volumeMin}–${state.volumeMax}",
            onClick = { onOpen(SettingsPage.RANGE) }
        )
        NavRow(
            title = "行为与动画",
            subtitle = "开机自启动 / 松手收起 / 弹出动画（${animModeLabel(state.animMode)}）",
            onClick = { onOpen(SettingsPage.BEHAVIOR) }
        )
        NavRow(
            title = "深色模式",
            subtitle = themeModeLabel(state.themeMode) + "（只影响设置页）",
            onClick = { onOpen(SettingsPage.THEME) }
        )
        NavRow(
            title = "备份与恢复",
            subtitle = "导出 / 导入 JSON，只恢复设置项",
            onClick = { onOpen(SettingsPage.BACKUP) }
        )
        NavRow(
            title = "关于",
            subtitle = "免责声明 · 版本 v${Disclaimer.VERSION} · GitHub 项目主页",
            onClick = { onOpen(SettingsPage.ABOUT) }
        )
        Text(
            text = context.getString(R.string.settings_footer),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

private fun animModeLabel(mode: String): String =
    ANIM_OPTIONS.firstOrNull { it.first == mode }?.second ?: mode

private fun themeModeLabel(mode: String): String =
    THEME_OPTIONS.firstOrNull { it.first == mode }?.second ?: mode

/** 一级目录里的条目：标题 + 副标题 + › */
@Composable
private fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "›",
                fontSize = 22.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ---------------- 二级页内容 ----------------

@Composable
private fun PermissionsContent(
    context: Context,
    state: UiState,
    notificationPermission: ManagedActivityResultLauncher<String, Boolean>,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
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
                subtitle = "用来调屏幕亮度 / 自动亮度开关；不给的话只能调音量",
                onAction = { openWriteSettings(context) }
            )
            HorizontalDivider()
            PermissionRow(
                title = "写入安全设置（切换系统深色模式）",
                granted = state.secureSettings,
                subtitle = "只能用 adb / Shizuku 授：pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS（点右边按钮复制命令）",
                onAction = { copySecureGrantCommand(context) }
            )
            HorizontalDivider()
            // v1.7：Shizuku（小米上深色 / 护眼 只能靠它的 shell 身份）
            PermissionRow(
                title = "Shizuku（可选：深色 / 护眼 真开关）",
                granted = state.shizukuGranted,
                subtitle = when {
                    !state.shizukuInstalled ->
                        "未安装 Shizuku。装了并授权后，面板上的深色/护眼可以直接切换，不用跳到系统设置页"
                    !state.shizukuRunning ->
                        "Shizuku 已安装但服务没在运行，请先打开 Shizuku App 启动服务（重启手机后也需要重启它）"
                    !state.shizukuGranted ->
                        "已检测到 Shizuku，点右边按钮授权一次即可（授权框由 Shizuku 弹出）"
                    else ->
                        "已授权：面板上的深色 / 护眼 会通过 Shizuku 直接切换"
                },
                onAction = {
                    when {
                        !state.shizukuInstalled -> Toast.makeText(
                            context,
                            "请先安装 Shizuku（可在应用商店或 GitHub 搜 Shizuku）",
                            Toast.LENGTH_LONG
                        ).show()

                        !state.shizukuRunning -> Toast.makeText(
                            context,
                            "请先启动 Shizuku 服务，再回来点这里授权",
                            Toast.LENGTH_LONG
                        ).show()

                        else -> ShizukuBridge.requestPermission()
                    }
                }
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
}

@Composable
private fun VolumeContent(context: Context, state: UiState, refresh: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("面板里的音量图标", fontWeight = FontWeight.SemiBold)
            Text(
                text = "面板上那条音量滑块上方有 4 个图标：媒体（喇叭）/ 铃声（铃铛）/ " +
                    "闹钟 / 通话。点哪个图标就切到哪条流，滑块与数值都跟着换。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "每条流的上限由系统决定（本机媒体 0–${state.volumeSystemMax} 档）。" +
                    "「调节范围」里的音量上下限只作用于媒体音量，其余三条流固定 0–系统上限。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "注意：铃声流在勿扰模式下可能被系统拒绝写入；部分 ROM 把铃声调到 0 会顺带切到静音 / 振动。" +
                    "通话流在没通话时写入的是「预设值」，来电时才生效。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ToggleRow(
                title = "调音量时显示系统音量条",
                subtitle = "拖动音量滑块时，把系统那个从侧边弹出的音量条一起显示出来（个别系统可能不响应）",
                checked = state.showSystemVolumeUi,
                onCheckedChange = { checked ->
                    Prefs.setShowSystemVolumeUi(context, checked)
                    refresh()
                }
            )
        }
    }
}

@Composable
private fun AppearanceContent(context: Context, state: UiState, refresh: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("蒙层与面板", fontWeight = FontWeight.SemiBold)

            NumberFieldSlider(
                title = "蒙层不透明度（0–255）",
                value = state.dimAlpha,
                range = 0..255,
                note = "0 = 完全透明（等于没有遮罩），255 = 纯黑遮住整屏",
                onChange = { v ->
                    Prefs.setDimAlpha(context, v)
                    refresh()
                }
            )

            // v1.10：空白处背景模糊（Android 12+，部分 ROM 不支持会自动忽略）
            NumberFieldSlider(
                title = "背景模糊强度（0–100，0=关）",
                value = state.blurLevel,
                range = 0..100,
                note = "给蒙层后面的内容加模糊（Android 12+；小米等 ROM 可能不支持，不支持时等同于纯蒙层）",
                onChange = { v ->
                    Prefs.setBlurLevel(context, v)
                    refresh()
                }
            )

            ToggleRow(
                title = "点击穿透",
                subtitle = if (state.dimAlpha != 0 || state.blurLevel != 0)
                    "当前暂停：蒙层不透明度和背景模糊均为 0 时才生效。需 Shizuku 授权。"
                else "轻点空白处会同时点击下方应用，需 Shizuku 授权。不影响下滑收起。",
                checked = state.tapThrough
            ) { enabled ->
                Prefs.setTapThrough(context, enabled)
                refresh()
            }
            Text("面板颜色", fontSize = 15.sp)
            ColorPalette(
                selected = state.cardColor,
                onPick = { color ->
                    Prefs.setCardColor(context, color)
                    refresh()
                }
            )
            HexColorField(
                rgb = state.cardColor,
                onApply = { rgb ->
                    Prefs.setCardColor(context, rgb)
                    refresh()
                }
            )

            NumberFieldSlider(
                title = "面板不透明度（0–255）",
                value = state.cardAlpha,
                range = 0..255,
                note = "0 = 面板看不见（只剩滑块），255 = 完全不透明",
                onChange = { v ->
                    Prefs.setCardAlpha(context, v)
                    refresh()
                }
            )
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("滑块", fontWeight = FontWeight.SemiBold)

            // v1.9：胶囊粗细
            NumberFieldSlider(
                title = "滑块粗细（dp）",
                value = state.trackHeightDp,
                range = 20..48,
                note = "胶囊的高度（20–48，默认 32）；圆角、图标、文字都会按新高度居中",
                onChange = { v ->
                    Prefs.setTrackHeightDp(context, v)
                    refresh()
                }
            )

            // v1.10：滑块操作方式（绝对 / 相对）
            Text("滑块操作方式", fontSize = 15.sp)
            listOf(
                Triple(Prefs.SLIDER_ABSOLUTE, "绝对（默认）", "按在哪就是哪：位置直接对应数值"),
                Triple(Prefs.SLIDER_RELATIVE, "相对", "按下不改值：向左移减小、向右移增大，按位移累加")
            ).forEach { (mode, label, desc) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            Prefs.setSliderMode(context, mode)
                            refresh()
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = state.sliderMode == mode,
                        onClick = {
                            Prefs.setSliderMode(context, mode)
                            refresh()
                        }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(label, fontSize = 15.sp)
                        Text(
                            text = desc,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (state.sliderMode == Prefs.SLIDER_RELATIVE) {
                NumberFieldSlider(
                    title = "相对模式灵敏度（50–200%）",
                    value = state.relativeScalePct,
                    range = 50..200,
                    note = "100% = 划满整条宽度刚好走完整个量程；越大越灵敏",
                    onChange = { v ->
                        Prefs.setRelativeScalePct(context, v)
                        refresh()
                    }
                )
            }

            Text("滑块颜色", fontSize = 15.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (state.sliderColor < 0) {
                        "当前：跟随面板（浅色面板自动用深蓝，深色面板用亮蓝）"
                    } else {
                        String.format("#%06X", state.sliderColor and 0xFFFFFF)
                    },
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        if (state.sliderColor < 0) {
                            Prefs.setSliderColor(context, 0x4FC3F7)
                        } else {
                            Prefs.setSliderAuto(context)
                        }
                        refresh()
                    }
                ) {
                    Text(if (state.sliderColor < 0) "改为自选" else "改回自动")
                }
            }
            if (state.sliderColor >= 0) {
                ColorPalette(
                    selected = state.sliderColor and 0xFFFFFF,
                    onPick = { color ->
                        Prefs.setSliderColor(context, color)
                        refresh()
                    },
                    colors = Prefs.ICON_COLORS
                )
                HexColorField(
                    rgb = state.sliderColor and 0xFFFFFF,
                    onApply = { rgb ->
                        Prefs.setSliderColor(context, rgb)
                        refresh()
                    }
                )
            }

            HorizontalDivider()

            ToggleRow(
                title = "显示滑块图标",
                subtitle = "滑块左端的太阳 / 喇叭图标；关掉后轨道里不再保留图标位置",
                checked = state.showIcons,
                onCheckedChange = { checked ->
                    Prefs.setShowIcons(context, checked)
                    refresh()
                }
            )
            HorizontalDivider()
            ToggleRow(
                title = "显示文字标签",
                subtitle = "亮度 / 媒体音量 两行文字（默认关闭，改用图标显示）",
                checked = state.showLabels,
                onCheckedChange = { checked ->
                    Prefs.setShowLabels(context, checked)
                    refresh()
                }
            )
            HorizontalDivider()
            // v1.7：亮度 / 音量胶囊互换位置
            ToggleRow(
                title = "音量胶囊在上",
                subtitle = "关着 = 亮度在上（默认）；打开后两条滑块上下互换",
                checked = state.swapSliders,
                onCheckedChange = { checked ->
                    Prefs.setSwapSliders(context, checked)
                    refresh()
                }
            )
            HorizontalDivider()
            // v1.7：亮度滑块的非线性曲线
            NumberFieldSlider(
                title = "亮度滑块曲线 γ×100（15–100）",
                value = state.brightnessGammaPct,
                range = 15..100,
                note = "100 = 线性；越小越接近系统亮度条。默认 34：滑块中点在亮度 35 左右（和你系统的亮度条一致）。音量滑块始终线性。",
                onChange = { v ->
                    Prefs.setBrightnessGammaPct(context, v)
                    refresh()
                }
            )
        }
    }

    // ---- v1.9：图标颜色 / 大小 ----
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("图标", fontWeight = FontWeight.SemiBold)
            Text("图标颜色", fontSize = 15.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (state.iconColor < 0) {
                        "当前：自动（未选中跟随面板深浅，选中/开启用强调色）"
                    } else {
                        "当前：" + String.format("#%06X", state.iconColor and 0xFFFFFF) +
                            "（只改未选中/未开启的普通图标；选中高亮仍用强调色）"
                    },
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        if (state.iconColor < 0) {
                            Prefs.setIconColor(context, 0xFFFFFF)
                        } else {
                            Prefs.setIconAuto(context)
                        }
                        refresh()
                    }
                ) {
                    Text(if (state.iconColor < 0) "改为自选" else "改回自动")
                }
            }
            if (state.iconColor >= 0) {
                ColorPalette(
                    selected = state.iconColor and 0xFFFFFF,
                    onPick = { color ->
                        Prefs.setIconColor(context, color)
                        refresh()
                    },
                    colors = Prefs.ICON_COLORS
                )
                HexColorField(
                    rgb = state.iconColor and 0xFFFFFF,
                    onApply = { rgb ->
                        Prefs.setIconColor(context, rgb)
                        refresh()
                    }
                )
            }
            // v1.10：选中 / 开启时的高亮色
            Text("选中 / 开启高亮色", fontSize = 15.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (state.highlightColor < 0) {
                        "当前：自动（深色面板用亮蓝，浅色面板用深蓝）"
                    } else {
                        "当前：" + String.format("#%06X", state.highlightColor and 0xFFFFFF)
                    },
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        if (state.highlightColor < 0) {
                            Prefs.setHighlightColor(context, 0xFF4FC3F7.toInt())
                        } else {
                            Prefs.setHighlightAuto(context)
                        }
                        refresh()
                    }
                ) {
                    Text(if (state.highlightColor < 0) "改为自选" else "改回自动")
                }
            }
            if (state.highlightColor >= 0) {
                ColorPalette(
                    selected = state.highlightColor and 0xFFFFFF,
                    onPick = { color ->
                        Prefs.setHighlightColor(context, color)
                        refresh()
                    },
                    colors = Prefs.ICON_COLORS
                )
                HexColorField(
                    rgb = state.highlightColor and 0xFFFFFF,
                    onApply = { rgb ->
                        Prefs.setHighlightColor(context, rgb)
                        refresh()
                    }
                )
            }
            NumberFieldSlider(
                title = "图标大小（dp）",
                value = state.iconSizeDp,
                range = 14..28,
                note = "作用于面板上所有图标（功能图标 / 滑块里的太阳喇叭 / 齿轮）；点击区还是 42dp 不变",
                onChange = { v ->
                    Prefs.setIconSizeDp(context, v)
                    refresh()
                }
            )
        }
    }

    // ---- v1.9：触感 ----
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("触感", fontWeight = FontWeight.SemiBold)
            ToggleRow(
                title = "点击图标振动",
                subtitle = "点功能图标 / 音量流图标 / 齿轮时轻震一下",
                checked = state.hapticTap,
                onCheckedChange = { checked ->
                    Prefs.setHapticTap(context, checked)
                    refresh()
                }
            )
            HorizontalDivider()
            ToggleRow(
                title = "拖动滑块振动",
                subtitle = "拖动时持续轻震，划得越快越密（约 110ms → 22ms 一次）；拖到 0 / 100% 端点还会咔哒一下",
                checked = state.hapticDrag,
                onCheckedChange = { checked ->
                    Prefs.setHapticDrag(context, checked)
                    refresh()
                }
            )
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("数值显示", fontWeight = FontWeight.SemiBold)
            VALUE_OPTIONS.forEach { (mode, label, desc) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            Prefs.setValueMode(context, mode)
                            refresh()
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = state.valueMode == mode,
                        onClick = {
                            Prefs.setValueMode(context, mode)
                            refresh()
                        }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(label, fontSize = 15.sp)
                        Text(
                            text = desc,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("位置", fontWeight = FontWeight.SemiBold)
            ToggleRow(
                title = "手动设置底部留白",
                subtitle = "关着 = 自动：系统导航栏高度 + 10dp 余量（你这台约 120px）；" +
                    "打开后下面的数值就是面板底边到屏幕底边的最终距离",
                checked = !state.bottomGapAuto,
                onCheckedChange = { manual ->
                    Prefs.setBottomGapAuto(context, !manual)
                    refresh()
                }
            )
            if (!state.bottomGapAuto) {
                val density = context.resources.displayMetrics.density
                NumberFieldSlider(
                    title = "底边距离（px）",
                    value = state.bottomGapPx,
                    range = 0..Prefs.MAX_BOTTOM_GAP_PX,
                    note = "= ${"%.1f".format(state.bottomGapPx / density)} dp（你的导航栏高 60px，填 60 就正好停在小白条上沿）",
                    onChange = { v ->
                        Prefs.setBottomGapPx(context, v)
                        refresh()
                    }
                )
            }
        }
    }
}

@Composable
private fun RangeContent(context: Context, state: UiState, refresh: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("亮度", fontWeight = FontWeight.SemiBold)
            Text(
                text = "滑块最左 / 最右就是你这里的两个数，超出范围的值写不进系统，" +
                    "外链（quicktune://）也一样受限。注意：最小值大于 0 时会调不到最暗。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            NumberFieldSlider(
                title = "亮度最小值",
                value = state.brightnessMin,
                range = 0..maxOf(0, state.brightnessMax - 1),
                onChange = { v ->
                    Prefs.setBrightnessMin(context, v.coerceAtMost(state.brightnessMax - 1))
                    refresh()
                }
            )
            NumberFieldSlider(
                title = "亮度最大值",
                value = state.brightnessMax,
                range = (state.brightnessMin + 1).coerceAtMost(255)..255,
                onChange = { v ->
                    Prefs.setBrightnessMax(context, v.coerceAtLeast(state.brightnessMin + 1))
                    refresh()
                }
            )
        }
    }

    // v1.6：四条音量流各自一组范围（媒体 / 铃声 / 闹钟 / 通话）
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("音量", fontWeight = FontWeight.SemiBold)
            Text(
                text = "每条流各自设最小 / 最大值，滑块的左右端就是你设的数。系统上限自动读取（媒体 0–150 档，" +
                    "其余按系统）。最小值大于 0 时会调不到完全静音。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            DeviceControls.VOLUME_STREAMS.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider()
                val sysMax = DeviceControls.maxVolume(context, item.stream).coerceAtLeast(1)
                // 用 UiState 里的值（不是直接读 Prefs），这样拖动后能及时重组刷新
                val range = state.volumeRanges.getOrElse(index) { 0 to sysMax }
                val min = range.first.coerceIn(0, sysMax)
                val max = range.second.coerceIn(0, sysMax)
                Text(
                    text = "${context.getString(item.nameResId)}（系统 0–$sysMax 档）",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                NumberFieldSlider(
                    title = "最小值",
                    value = min,
                    range = 0..maxOf(0, max - 1),
                    onChange = { v ->
                        Prefs.setVolumeMin(context, item.id, v.coerceAtMost(max - 1))
                        refresh()
                    }
                )
                NumberFieldSlider(
                    title = "最大值",
                    value = max,
                    range = (min + 1).coerceAtMost(sysMax)..sysMax,
                    onChange = { v ->
                        Prefs.setVolumeMax(context, item.id, v.coerceAtLeast(min + 1))
                        refresh()
                    }
                )
            }
        }
    }
}

@Composable
private fun BehaviorContent(context: Context, state: UiState, refresh: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("行为", fontWeight = FontWeight.SemiBold)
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
                    refresh()
                }
            )
            HorizontalDivider()
            ToggleRow(
                title = "松手后自动收起",
                subtitle = "开着：滑块松手就消失；关掉：需要点一下滑块外的空白处才消失",
                checked = state.autoHide,
                onCheckedChange = { checked ->
                    Prefs.setAutoHideOnRelease(context, checked)
                    refresh()
                }
            )
        }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text("弹出动画", fontWeight = FontWeight.SemiBold)
            Text(
                text = "面板出现和收起时的过渡效果（系统关了动画时会自动降级为淡入淡出）",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ANIM_OPTIONS.forEach { (mode, label, desc) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            Prefs.setAnimMode(context, mode)
                            refresh()
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = state.animMode == mode,
                        onClick = {
                            Prefs.setAnimMode(context, mode)
                            refresh()
                        }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(label, fontSize = 15.sp)
                        Text(
                            text = desc,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeContent(
    context: Context,
    state: UiState,
    themeMode: String,
    themePreset: String,
    themeCustom: Int,
    onApplyTheme: (mode: String, preset: String, custom: Int) -> Unit,
    refresh: () -> Unit,
) {
    val currentMode = state.themeMode
    val currentPreset = Prefs.themePreset(context)
    val currentCustom = Prefs.themeCustomColor(context)

    fun apply(mode: String = currentMode, preset: String = currentPreset, custom: Int = currentCustom) {
        onApplyTheme(mode, preset, custom)
        refresh()
    }

    // ---- 深浅 ----
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "只影响设置页的深浅色 / 配色。悬浮面板的颜色在「外观」里单独设置，不受这里影响。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            THEME_OPTIONS.forEach { (mode, label, desc) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { apply(mode = mode) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = themeMode == mode,
                        onClick = { apply(mode = mode) }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(label, fontSize = 15.sp)
                        Text(
                            text = desc,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    // ---- 配色预设 ----
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("主题配色", fontWeight = FontWeight.SemiBold)
            Text(
                text = "选中一套搭配好的配色，设置页整体会跟着换色（会关闭系统动态取色）",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // 默认（跟随系统取色）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { apply(preset = Prefs.THEME_PRESET_DEFAULT) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = themePreset == Prefs.THEME_PRESET_DEFAULT,
                    onClick = { apply(preset = Prefs.THEME_PRESET_DEFAULT) }
                )
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
                Text("默认（跟随系统）", fontSize = 15.sp, modifier = Modifier.padding(start = 10.dp))
            }

            THEME_PRESETS.forEach { preset ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { apply(preset = preset.id) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = themePreset == preset.id,
                        onClick = { apply(preset = preset.id) }
                    )
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF000000.toInt() or (preset.seed and 0xFFFFFF)))
                    )
                    Text(preset.name, fontSize = 15.sp, modifier = Modifier.padding(start = 10.dp))
                }
            }

            // 自定义主色
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { apply(preset = Prefs.THEME_PRESET_CUSTOM) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = themePreset == Prefs.THEME_PRESET_CUSTOM,
                    onClick = { apply(preset = Prefs.THEME_PRESET_CUSTOM) }
                )
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF000000.toInt() or (themeCustom and 0xFFFFFF)))
                )
                Text("自定义主色", fontSize = 15.sp, modifier = Modifier.padding(start = 10.dp))
            }
            if (themePreset == Prefs.THEME_PRESET_CUSTOM) {
                ColorPalette(
                    selected = themeCustom and 0xFFFFFF,
                    onPick = { color -> apply(preset = Prefs.THEME_PRESET_CUSTOM, custom = color) },
                    colors = Prefs.ICON_COLORS
                )
                HexColorField(
                    rgb = themeCustom and 0xFFFFFF,
                    onApply = { rgb -> apply(preset = Prefs.THEME_PRESET_CUSTOM, custom = rgb) }
                )
            }
        }
    }

    // ---- 保存当前配色 ----
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("我的配色（最多 ${Prefs.MAX_SAVED_THEMES} 条）", fontWeight = FontWeight.SemiBold)
            Text(
                text = "把当前「深浅模式 + 主色」存成一条，以后点一下切回来",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val currentSeed = when (themePreset) {
                Prefs.THEME_PRESET_CUSTOM -> themeCustom and 0xFFFFFF
                else -> THEME_PRESETS.firstOrNull { it.id == themePreset }?.seed ?: 0x6750A4
            }
            OutlinedButton(
                onClick = {
                    val ok = Prefs.addSavedTheme(
                        context,
                        SavedTheme(
                            "我的配色${Prefs.savedThemes(context).size + 1}",
                            currentSeed,
                            currentMode
                        )
                    )
                    if (!ok) {
                        Toast.makeText(context, "最多存 ${Prefs.MAX_SAVED_THEMES} 条，先删一条", Toast.LENGTH_SHORT).show()
                    }
                    refresh()
                }
            ) { Text("保存当前配色") }

            if (state.savedThemes.isEmpty()) {
                Text(
                    text = "还没有保存的配色",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                state.savedThemes.forEachIndexed { index, saved ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF000000.toInt() or (saved.color and 0xFFFFFF)))
                        )
                        Text(
                            text = saved.name + " · " + themeModeLabel(saved.mode),
                            fontSize = 14.sp,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 10.dp)
                        )
                        TextButton(onClick = {
                            apply(mode = saved.mode, preset = Prefs.THEME_PRESET_CUSTOM, custom = saved.color)
                        }) { Text("使用") }
                        TextButton(onClick = {
                            Prefs.removeSavedTheme(context, index)
                            refresh()
                        }) { Text("删除") }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupContent(onExport: () -> Unit, onImport: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "导出成一个 JSON 文件，导出时可以自己挑目录和文件名；恢复时选中那个文件即可。" +
                    "只恢复设置项，不会改动当前的亮度 / 音量。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onExport) {
                    Text("导出备份")
                }
                OutlinedButton(onClick = onImport) {
                    Text("从备份恢复")
                }
            }
        }
    }
}

@Composable
private fun AboutContent(onShowDisclaimer: () -> Unit) {
    val context = LocalContext.current
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onShowDisclaimer),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("免责声明", fontSize = 15.sp)
                    Text(
                        text = Disclaimer.SUMMARY,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "查看全部",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            HorizontalDivider()
            Text(
                text = "版本 v${Disclaimer.VERSION} · 代码由 AI 生成（Operit / deepseek-v4-flash），未经人工逐行审阅",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider()
            Text(
                text = "项目主页（GitHub）",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = Disclaimer.GITHUB_URL,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { openUrl(context, Disclaimer.GITHUB_URL) }
            )
        }
    }
}

// ---------------- 公共组件 ----------------

@Composable
private fun DisclaimerPage(
    modifier: Modifier = Modifier,
    onConfirm: () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("免责声明", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(
            text = "继续使用即视为你已阅读并同意以下声明；若不同意，请立即卸载本软件。",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = Disclaimer.FULL,
            fontSize = 13.sp,
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        )
        Button(
            onClick = onConfirm,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("我已阅读并知晓")
        }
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

/**
 * 滑块 + 右侧"数字按钮"：点按钮会展开一个输入框，可以精确敲数值（越界自动夹回）。
 */
@Composable
private fun NumberFieldSlider(
    title: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
    note: String? = null,
) {
    var editing by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(value.toString()) }
    val low = range.first
    val high = if (range.last < low) low else range.last

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 15.sp, modifier = Modifier.weight(1f))
            TextButton(
                onClick = {
                    text = value.coerceIn(low, high).toString()
                    editing = !editing
                }
            ) {
                Text("$value ✎", fontSize = 14.sp)
            }
        }
        if (editing) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { input -> text = input.filter { it.isDigit() }.take(4) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        text.toIntOrNull()?.let { typed ->
                            onChange(typed.coerceIn(low, high))
                        }
                        editing = false
                    }
                ) { Text("确定") }
                TextButton(onClick = { editing = false }) { Text("取消") }
            }
        }
        Slider(
            value = value.coerceIn(low, high).toFloat(),
            onValueChange = { onChange(it.roundToInt().coerceIn(low, high)) },
            valueRange = low.toFloat()..high.toFloat(),
            enabled = high > low,
            modifier = Modifier.fillMaxWidth()
        )
        if (note != null) {
            Text(
                text = note,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 8 色色板 */
@Composable
private fun ColorPalette(
    selected: Int,
    onPick: (Int) -> Unit,
    colors: List<Int> = Prefs.CARD_COLORS,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        colors.forEach { color ->
            val isSelected = (selected and 0xFFFFFF) == color
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF000000.toInt() or color))
                    .border(
                        width = if (isSelected) 3.dp else 1.dp,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        shape = CircleShape
                    )
                    .clickable { onPick(color) }
            )
        }
    }
}

/** 十六进制颜色输入（只支持 #RGB / #RRGGBB，不支持 8 位） */
@Composable
private fun HexColorField(rgb: Int, onApply: (Int) -> Unit) {
    var text by remember { mutableStateOf(String.format("#%06X", rgb and 0xFFFFFF)) }
    var error by remember { mutableStateOf<String?>(null) }

    // 别处（点色板 / 恢复备份）把颜色改了，输入框跟着刷新
    LaunchedEffect(rgb) {
        text = String.format("#%06X", rgb and 0xFFFFFF)
        error = null
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { input ->
                text = input.take(7)
                error = null
            },
            singleLine = true,
            label = { Text("十六进制") },
            isError = error != null,
            modifier = Modifier.weight(1f)
        )
        TextButton(
            onClick = {
                val parsed = parseHexRgb(text)
                if (parsed == null) {
                    error = "只支持 #RGB 或 #RRGGBB（6 位，不支持 8 位）"
                } else {
                    onApply(parsed)
                    text = String.format("#%06X", parsed)
                    error = null
                }
            }
        ) { Text("应用") }
    }
    if (error != null) {
        Text(
            text = error ?: "",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.error
        )
    }
}

/** #RGB / #RRGGBB → RGB（失败返回 null） */
private fun parseHexRgb(input: String): Int? {
    var s = input.trim().removePrefix("#")
    if (s.length == 3) {
        s = s.map { "$it$it" }.joinToString("")
    }
    if (s.length != 6) return null
    if (s.any { it !in '0'..'9' && it.lowercaseChar() !in 'a'..'f' }) return null
    return s.toLong(16).toInt() and 0xFFFFFF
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

/** 复制「写入安全设置」的授权命令（只能在 adb / Shizuku 里执行） */
private fun copySecureGrantCommand(context: Context) {
    val cmd = "pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS"
    runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("quicktune", cmd))
        Toast.makeText(context, "已复制命令：$cmd", Toast.LENGTH_LONG).show()
    }
}

private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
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