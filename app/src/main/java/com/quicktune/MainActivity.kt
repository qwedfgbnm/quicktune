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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.RadioButton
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
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.content.ContextCompat
import com.quicktune.ui.theme.QuickTuneTheme
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SHOW_DISCLAIMER = "show_disclaimer"
        const val ACTION_CLOSE_SETTINGS = "com.quicktune.action.CLOSE_SETTINGS"

        /**
         * 兜底时间戳：入口（图标 / 磁贴 / 常驻通知）弹出面板时记录当前时刻（uptimeMillis）。
         * 即使广播没收到（例如进程被回收后任务被还原），2 秒内被还原出来的设置页也会自己关掉。
         * 面板里点"设置"时会先把它清零，避免误伤正常打开设置页。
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
            QuickTuneTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    SettingsScreen(
                        showDisclaimerOnStart = showDisclaimer,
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

@Composable
private fun SettingsScreen(
    showDisclaimerOnStart: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var state by remember { mutableStateOf(readState(context)) }
    var showDisclaimer by remember { mutableStateOf(showDisclaimerOnStart) }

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

        // ---- 外观 ----
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("外观", fontWeight = FontWeight.SemiBold)

                // v1.3：透明度改成 0..255 的 alpha，右侧数字按钮可精确输入
                NumberFieldSlider(
                    title = "蒙层不透明度（0–255）",
                    value = state.dimAlpha,
                    range = 0..255,
                    note = "0 = 完全透明（等于没有遮罩），255 = 纯黑遮住整屏",
                    onChange = { v ->
                        Prefs.setDimAlpha(context, v)
                        state = readState(context)
                    }
                )

                Text("面板颜色", fontSize = 15.sp)
                ColorPalette(
                    selected = state.cardColor,
                    onPick = { color ->
                        Prefs.setCardColor(context, color)
                        state = readState(context)
                    }
                )
                HexColorField(
                    rgb = state.cardColor,
                    onApply = { rgb ->
                        Prefs.setCardColor(context, rgb)
                        state = readState(context)
                    }
                )

                NumberFieldSlider(
                    title = "面板不透明度（0–255）",
                    value = state.cardAlpha,
                    range = 0..255,
                    note = "0 = 面板看不见（只剩滑块），255 = 完全不透明",
                    onChange = { v ->
                        Prefs.setCardAlpha(context, v)
                        state = readState(context)
                    }
                )

                HorizontalDivider()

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
                            state = readState(context)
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
                            state = readState(context)
                        }
                    )
                    HexColorField(
                        rgb = state.sliderColor and 0xFFFFFF,
                        onApply = { rgb ->
                            Prefs.setSliderColor(context, rgb)
                            state = readState(context)
                        }
                    )
                }

                HorizontalDivider()

                ToggleRow(
                    title = "手动设置底部留白",
                    subtitle = "关着 = 自动：系统导航栏高度 + 10dp 余量（你这台约 120px）；" +
                        "打开后下面的数值就是面板底边到屏幕底边的最终距离",
                    checked = !state.bottomGapAuto,
                    onCheckedChange = { manual ->
                        Prefs.setBottomGapAuto(context, !manual)
                        state = readState(context)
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
                            state = readState(context)
                        }
                    )
                }

                HorizontalDivider()

                // v1.4：数值显示三选一（不显示 / 百分比 / 原始数值）
                Text("数值显示", fontSize = 15.sp)
                VALUE_OPTIONS.forEach { (mode, label, desc) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                Prefs.setValueMode(context, mode)
                                state = readState(context)
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = state.valueMode == mode,
                            onClick = {
                                Prefs.setValueMode(context, mode)
                                state = readState(context)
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
                HorizontalDivider()
                ToggleRow(
                    title = "显示文字标签",
                    subtitle = "亮度 / 媒体音量 两行文字（默认关闭，改用图标显示）",
                    checked = state.showLabels,
                    onCheckedChange = { checked ->
                        Prefs.setShowLabels(context, checked)
                        state = readState(context)
                    }
                )
                HorizontalDivider()
                ToggleRow(
                    title = "显示滑块图标",
                    subtitle = "滑块左端的太阳 / 喇叭图标；关掉后轨道里不再保留图标位置",
                    checked = state.showIcons,
                    onCheckedChange = { checked ->
                        Prefs.setShowIcons(context, checked)
                        state = readState(context)
                    }
                )
                HorizontalDivider()
                ToggleRow(
                    title = "调音量时显示系统音量条",
                    subtitle = "拖动音量滑块时，把系统那个从侧边弹出的音量条一起显示出来（个别系统可能不响应）",
                    checked = state.showSystemVolumeUi,
                    onCheckedChange = { checked ->
                        Prefs.setShowSystemVolumeUi(context, checked)
                        state = readState(context)
                    }
                )
            }
        }

        // ---- 调节范围（限制型） ----
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("调节范围（限制型）", fontWeight = FontWeight.SemiBold)
                Text(
                    text = "滑块最左 / 最右就是你这里的两个数，超出范围的值写不进系统，" +
                        "外链（quicktune://）也一样受限。注意：最小值大于 0 时会调不到最暗 / 完全静音。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "你这台机器的系统上限：亮度 0–255，媒体音量 0–${state.volumeSystemMax} 档（自动读取）",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                NumberFieldSlider(
                    title = "亮度最小值",
                    value = state.brightnessMin,
                    range = 0..maxOf(0, state.brightnessMax - 1),
                    onChange = { v ->
                        Prefs.setBrightnessMin(context, v.coerceAtMost(state.brightnessMax - 1))
                        state = readState(context)
                    }
                )
                NumberFieldSlider(
                    title = "亮度最大值",
                    value = state.brightnessMax,
                    range = (state.brightnessMin + 1).coerceAtMost(255)..255,
                    onChange = { v ->
                        Prefs.setBrightnessMax(context, v.coerceAtLeast(state.brightnessMin + 1))
                        state = readState(context)
                    }
                )

                HorizontalDivider()

                NumberFieldSlider(
                    title = "音量最小值",
                    value = state.volumeMin,
                    range = 0..maxOf(0, state.volumeMax - 1),
                    onChange = { v ->
                        Prefs.setVolumeMin(context, v.coerceAtMost(state.volumeMax - 1))
                        state = readState(context)
                    }
                )
                NumberFieldSlider(
                    title = "音量最大值",
                    value = state.volumeMax,
                    range = (state.volumeMin + 1).coerceAtMost(state.volumeSystemMax)..state.volumeSystemMax,
                    onChange = { v ->
                        Prefs.setVolumeMax(context, v.coerceAtLeast(state.volumeMin + 1))
                        state = readState(context)
                    }
                )
            }
        }

        // ---- 过渡动画 ----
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
                                state = readState(context)
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = state.animMode == mode,
                            onClick = {
                                Prefs.setAnimMode(context, mode)
                                state = readState(context)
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

        // ---- 备份与恢复 ----
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("备份与恢复", fontWeight = FontWeight.SemiBold)
                Text(
                    text = "导出成一个 JSON 文件，导出时可以自己挑目录和文件名；恢复时选中那个文件即可。" +
                        "只恢复设置项，不会改动当前的亮度 / 音量。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { exportLauncher.launch(Backup.defaultFileName()) }) {
                        Text("导出备份")
                    }
                    OutlinedButton(
                        onClick = {
                            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        }
                    ) {
                        Text("从备份恢复")
                    }
                }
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

        // ---- 关于 ----
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("关于", fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showDisclaimer = true },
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
            }
        }

        // ---- 最底部：GitHub 项目主页 ----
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
        Text(
            text = context.getString(R.string.settings_footer),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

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
 * v1.3 的透明度 / 底部留白 / 亮度音量范围都用它。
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
private fun ColorPalette(selected: Int, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Prefs.CARD_COLORS.forEach { color ->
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