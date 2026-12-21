package com.quicktune

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import rikka.shizuku.Shizuku

/**
 * Shizuku 桥（v1.7）。
 *
 * 为什么需要它：小米 / HyperOS 把"切全局深色"和"护眼开关"都设成只有 shell / 系统身份才能改
 * （普通 App 走 UiModeManager 会被拒、写 Settings.System 会抛 IllegalArgumentException）。
 * Shizuku 用 adb/root 身份跑一个服务，App 授权后可以借用它的 shell 身份执行**固定的两条命令**：
 *   - cmd uimode night yes|no
 *   - settings put system screen_paper_mode_enabled 1|0
 * 只允许这两条，不接受任何外部传入的字符串（URL Scheme 也不会开这个口子）。
 */
object ShizukuBridge {

    private const val TAG = "QuickTune"
    const val REQUEST_CODE = 4321
    const val PACKAGE_NAME = "moe.shizuku.privileged.api"

    /** Shizuku App 是否已安装 */
    fun isInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(PACKAGE_NAME, 0)
        true
    }.getOrDefault(false)

    /** Shizuku 服务是否在运行（binder 活着） */
    fun isRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    /** 是否已经授权给本 App */
    fun isGranted(): Boolean {
        if (!isRunning()) return false
        return runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    /** 弹出 Shizuku 的授权框（必须在有前台 Activity 的时候调用） */
    fun requestPermission() {
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
            .onFailure { Log.w(TAG, "Shizuku.requestPermission failed", it) }
    }

    /**
     * 以 shell 身份执行命令。只在已运行 + 已授权时可用。
     * 只应该传本文件里写死的那两条命令。
     */
fun runShell(command: String): Boolean {
        if (!isGranted()) return false
        return try {
            // Shizuku.newProcess 在 13.x 里是 private static（公开的是 binder 接口），反射调用它
            val method = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            method.isAccessible = true
            val process = method.invoke(null, arrayOf("sh", "-c", command), null, null) as Process
            val code = process.waitFor()
            val out = runCatching {
                process.inputStream.bufferedReader().use { it.readText() }.trim()
            }.getOrDefault("")
            if (out.isNotEmpty()) Log.i(TAG, "shizuku cmd rc=$code out=$out")
            else Log.i(TAG, "shizuku cmd rc=$code")
            code == 0
        } catch (e: Exception) {
            Log.w(TAG, "shizuku runShell failed: $command", e)
            false
        }
    }

    // ---------- 两个具体动作（写死，不接受外部字符串） ----------

    fun setNightMode(dark: Boolean): Boolean =
        runShell("cmd uimode night " + if (dark) "yes" else "no")

    fun setPaperMode(context: Context, on: Boolean): Boolean {
        val key = DeviceControls.eyeCareKeyName(context) ?: return false
        return runShell("settings put system $key " + if (on) 1 else 0)
    }

    /**
     * v1.10：把"收起面板那一下点击"透传给下面的 App（用 shell 的 input tap）。
     * 坐标是整数屏幕坐标，只会拼进这条写死的命令里。
     */
    fun tap(x: Int, y: Int): Boolean = runShell("input tap $x $y")
}