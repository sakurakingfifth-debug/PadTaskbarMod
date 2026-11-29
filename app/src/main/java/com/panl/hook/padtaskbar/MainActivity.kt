package com.panl.hook.padtaskbar

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.concurrent.TimeUnit

/**
 * 设置页宿主：只做「读配置 / 写配置 / 重启桌面 / 权限」这些事，
 * 界面全部交给 Compose（[PadTaskbarApp]）。
 */
class MainActivity : ComponentActivity() {

    private lateinit var ui: UiState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        applyBarAppearance()

        ui = UiState()
        readSettings()
        repairTaskbarEntries()
        ui.version = versionText()
        ui.currentVersion = currentVersionName()
        ui.updateSummary = getString(R.string.update_summary_idle, ui.currentVersion)
        ui.page = savedInstanceState?.getInt(STATE_PAGE, 0) ?: 0
        refreshStatus()

        ui.onSaveRestart = { saveAndRestart(true) }
        ui.onSave = { saveAndRestart(false) }
        ui.onForceStop = { forceStopLauncher() }
        ui.onGrant = { requestWriteSettings() }
        // 桌面图标：直接改 activity-alias 的启用状态，点一下立即生效
        ui.onHideIcons = { hidden ->
            Thread {
                val ok = applyHideIcons(hidden)
                // 组件状态变了系统未必通知到 ColorOS 桌面，推一个令牌让它在 onResume 时自己重载
                if (ok) bumpIconRefreshToken()
                runOnUiThread {
                    // 以系统里的实际状态为准，避免 UI 和真实状态不一致
                    ui.hideIcons = !isLauncherIconEnabled()
                    if (ok) {
                        toast(if (hidden) R.string.toast_icons_hidden else R.string.toast_icons_shown)
                    } else {
                        ui.message = getString(R.string.toast_icons_failed)
                    }
                }
            }.start()
        }
        // 关于：GitHub 直接开浏览器，「软件更新」是独立页
        ui.onOpenGithub = { openUrl(Update.GITHUB_URL) }
        ui.onOpenUpdate = { startActivity(Intent(this, UpdateActivity::class.java)) }
        ui.onOpenTaskbarSettings = { openTaskbarSettings() }

        ui.onReset = {
            ui.enabled = false
            ui.forcePhone = false
            ui.hideHandle = false
            ui.blur = false
            ui.dockGlow = Cfg.DEF_DOCK_GLOW == 1
            ui.persistent = false
            ui.height = Cfg.DEF_HEIGHT
            ui.icon = Cfg.DEF_ICON
            ui.touch = Cfg.DEF_TOUCH
            ui.radiusOn = false
            ui.radius = Cfg.DEF_RADIUS_DOCK
            ui.theme = AppThemeStyle.EXPRESSIVE
            ui.message = getString(R.string.toast_reset)
        }

        setContentView(ComposeView(this).apply {
            setContent { PadTaskbarApp(ui) }
        })
    }

    override fun onResume() {
        super.onResume()
        applyBarAppearance()
        refreshStatus()
    }

    /**
     * 状态栏 / 导航栏图标跟随日夜间：浅色界面用深色图标，深色界面用浅色图标。
     * 界面是 edge-to-edge 的，不显式设置的话系统可能沿用主题默认值，
     * 出现「浅色背景 + 白色图标」这种看不清的情况。
     */
    private fun applyBarAppearance() {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = !night
        controller.isAppearanceLightNavigationBars = !night
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_PAGE, ui.page)
    }

    // ---------- 状态 ----------

    private fun refreshStatus() {
        val can = Settings.System.canWrite(this)
        ui.granted = can
        ui.statusTitle = getString(if (can) R.string.status_granted else R.string.status_denied)
        ui.statusBody = getString(if (can) R.string.status_body_granted else R.string.status_body_denied)
    }

    private fun versionText(): String = try {
        val pi = packageManager.getPackageInfo(packageName, 0)
        getString(R.string.version_fmt, pi.versionName, pi.longVersionCode)
    } catch (t: Throwable) {
        ""
    }

    private fun currentVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (t: Throwable) {
        "?"
    }

    // ---------- 关于 ----------

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (t: Throwable) {
            ui.message = getString(R.string.toast_no_browser)
        }
    }

    private fun readSettings() {
        ui.enabled = geti(Cfg.K_ENABLED, 0) == 1
        ui.forcePhone = geti(Cfg.K_FORCE_PHONE, 0) == 1
        ui.hideHandle = geti(Cfg.K_HIDE_HANDLE, 0) == 1
        ui.hideIcons = !isLauncherIconEnabled()
        // 没设置过就跟随系统自己的键（17.5.5 的 Pad 设置页已经不显示这一项，但值还在）
        val mode = geti(Cfg.K_TRANSIENT, Cfg.TRANSIENT_UNSET)
        ui.persistent = if (mode == Cfg.TRANSIENT_PERSISTENT || mode == Cfg.TRANSIENT_FLOATING) {
            mode == Cfg.TRANSIENT_PERSISTENT
        } else {
            geti(Cfg.K_ROM_TRANSIENT, Cfg.TRANSIENT_FLOATING) == Cfg.TRANSIENT_PERSISTENT
        }
        ui.blur = geti(Cfg.K_BLUR, 0) == 1
        ui.dockGlow = geti(Cfg.K_DOCK_GLOW, Cfg.DEF_DOCK_GLOW) == 1
        ui.height = Cfg.clamp(geti(Cfg.K_HEIGHT, Cfg.DEF_HEIGHT))
        ui.icon = Cfg.clamp(geti(Cfg.K_ICON, Cfg.DEF_ICON))
        ui.touch = Cfg.clamp(geti(Cfg.K_TOUCH, Cfg.DEF_TOUCH))
        ui.radiusOn = geti(Cfg.K_RADIUS_DOCK_ON, 0) == 1
        ui.radius = Cfg.clampRadius(geti(Cfg.K_RADIUS_DOCK, Cfg.DEF_RADIUS_DOCK))
        ui.theme = AppThemeStyle.fromKey(geti(Cfg.K_THEME, 0))
    }

    // ---------- 操作 ----------

    /**
     * 修一次 ROM 侧的入口开关。
     *
     * `enable_launcher_tools_longpress_entry` / `..._transient_entry` 都是 Settings.System、
     * 默认 1，但 ROM 在升级/数据迁移后会把它们写成 0 —— 表现就是长按桌面图标的菜单里
     * 少了「任务栏设置」，上滑也不再出悬浮任务栏。这里只在「手机强制开启任务栏」打开时
     * 把它们写回 1（没有写设置权限就跳过，不打扰用户）。
     */
    private fun repairTaskbarEntries() {
        if (!ui.forcePhone) return
        if (!Settings.System.canWrite(this)) return
        Thread {
            try {
                if (geti(Cfg.K_TOOLS_LONG_PRESS, 1) != 1) put(Cfg.K_TOOLS_LONG_PRESS, 1)
                if (geti(Cfg.K_TOOLS_TRANSIENT, 1) != 1) put(Cfg.K_TOOLS_TRANSIENT, 1)
            } catch (t: Throwable) {
                // 修不上就算了，别影响设置页
            }
        }.start()
    }

    private fun saveAndRestart(restart: Boolean) {
        val h = ui.height
        val i = ui.icon
        val t = ui.touch
        val en = ui.enabled
        val force = ui.forcePhone
        val hide = ui.hideHandle
        val blur = ui.blur
        val dockGlow = ui.dockGlow
        val rdOn = ui.radiusOn
        val rd = ui.radius
        val theme = ui.theme.key
        val persistent = ui.persistent

        Thread {
            var ok = put(Cfg.K_HEIGHT, h) and put(Cfg.K_ICON, i) and put(Cfg.K_TOUCH, t)
            ok = ok and put(Cfg.K_ENABLED, if (en) 1 else 0)
            ok = ok and put(Cfg.K_FORCE_PHONE, if (force) 1 else 0)
            ok = ok and put(Cfg.K_HIDE_HANDLE, if (hide) 1 else 0)
            ok = ok and put(
                Cfg.K_TRANSIENT,
                if (persistent) Cfg.TRANSIENT_PERSISTENT else Cfg.TRANSIENT_FLOATING
            )
            ok = ok and put(Cfg.K_BLUR, if (blur) 1 else 0)
            ok = ok and put(Cfg.K_DOCK_GLOW, if (dockGlow) 1 else 0)
            ok = ok and put(Cfg.K_RADIUS_DOCK_ON, if (rdOn) 1 else 0)
            ok = ok and put(Cfg.K_RADIUS_DOCK, rd)
            ok = ok and put(Cfg.K_THEME, theme)
            // 强制开启时，同时把系统桌面自己的任务栏总开关打开，
            // 并把「长按菜单的任务栏入口」「悬浮任务栏入口」这两个也置 1
            // —— ROM 在升级/迁移时会把它们写成 0，表现就是长按菜单里
            //    少了「任务栏设置」、上滑也不出悬浮栏。
            if (force) {
                ok = ok and put(Cfg.K_LAUNCHER_TASKBAR, 1)
                ok = ok and put(Cfg.K_TOOLS_LONG_PRESS, 1)
                ok = ok and put(Cfg.K_TOOLS_TRANSIENT, 1)
            }

            if (!ok) {
                runOnUiThread {
                    ui.message = getString(R.string.toast_save_failed)
                    requestWriteSettings()
                }
                return@Thread
            }
            if (!restart) {
                runOnUiThread { ui.message = getString(R.string.toast_saved) }
                return@Thread
            }
            val stopped = su("am force-stop " + Cfg.LAUNCHER_PKG) == 0
            runOnUiThread {
                // 成功走 Toast：桌面被杀掉后设置页立刻退到后台，Snackbar 根本看不到，
                // 只有 Toast 是系统窗口，能盖在别的应用上面。
                if (stopped) {
                    toast(R.string.toast_saved_restarted)
                } else {
                    ui.message = getString(R.string.toast_saved_no_root)
                    openLauncherAppInfo()
                }
            }
        }.start()
    }

    private fun forceStopLauncher() {
        Thread {
            val stopped = su("am force-stop " + Cfg.LAUNCHER_PKG) == 0
            runOnUiThread {
                if (stopped) {
                    toast(R.string.toast_stopped)
                } else {
                    ui.message = getString(R.string.toast_no_root)
                    openLauncherAppInfo()
                }
            }
        }.start()
    }

    // ---------- 工具 ----------

    /** 系统 Toast（必须在主线程调用）。用于「桌面已经被杀掉」这类 Snackbar 看不到的场景。 */
    private fun toast(res: Int) {
        Toast.makeText(this, res, Toast.LENGTH_SHORT).show()
    }

    /**
     * 桌面图标所在的 activity-alias。
     *
     * 图标挂在 alias 上而不是 MainActivity 自己身上，这样「隐藏图标」只是禁用这一个组件，
     * 设置页本身仍可通过 LSPosed 的 MODULE_SETTINGS 或 `padtaskbar://open` 打开。
     */
    private fun launcherAlias(): ComponentName =
        ComponentName(this, packageName + "." + Cfg.LAUNCHER_ALIAS)

    /**
     * 桌面图标当前是否可见。
     *
     * 只有 DEFAULT（未显式设置过）算「可见」；三种 DISABLED 状态都算隐藏。
     * `DISABLED_UNTIL_USED` 也是禁用，虽然首次使用会自动启用，但当前不可见。
     */
    private fun isLauncherIconEnabled(): Boolean =
        when (packageManager.getComponentEnabledSetting(launcherAlias())) {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> false
            else -> true
        }

    /**
     * 启用 / 禁用桌面图标组件。
     *
     * `DONT_KILL_APP` 很关键：不加的话系统会杀掉本进程，设置页当场闪退。
     * 返回是否成功（组件名写错、被设备管理策略拦截等情况会抛异常）。
     */
    private fun applyHideIcons(hidden: Boolean): Boolean = try {
        packageManager.setComponentEnabledSetting(
            launcherAlias(),
            if (hidden) PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )
        true
    } catch (t: Throwable) {
        false
    }

    /**
     * 通知桌面「图标状态变了，去重载」。
     *
     * 只写一个递增的令牌，真正的重载动作由桌面进程里的 hook 做
     * （`MainHook.hookIconRefresh`：`Launcher.onResume` 发现令牌变化 → `LauncherModel.forceReload`）。
     * 这样不用 root、也不用杀掉桌面进程。
     */
    private fun bumpIconRefreshToken() {
        val next = geti(Cfg.K_ICON_REFRESH, 0)
        put(Cfg.K_ICON_REFRESH, if (next >= Int.MAX_VALUE - 1) 1 else next + 1)
    }

    private fun geti(key: String, def: Int): Int = try {
        Settings.System.getInt(contentResolver, key, def)
    } catch (t: Throwable) {
        def
    }

    /** 优先用 WRITE_SETTINGS 权限写入；没有权限则走 root 的 settings 命令。 */
    private fun put(key: String, v: Int): Boolean {
        try {
            if (Settings.System.canWrite(this)) {
                return Settings.System.putInt(contentResolver, key, v)
            }
        } catch (ignored: Throwable) {
        }
        return su("settings put system $key $v") == 0
    }

    private fun requestWriteSettings() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (ignored: Throwable) {
        }
    }

    /**
     * 打开系统自带的「任务栏」设置页。
     *
     * 这一页是桌面 APK 里的 `LauncherTaskbarSettingActivity`，里面就是
     * 「应用内显示任务栏」「任务栏显示方式（悬浮 / 常驻）」「任务栏显示内容」这些开关。
     *
     * 手机上 ROM 不会在「桌面设置」里给入口（那是 Pad 机型的菜单），但这页本身没被裁掉。
     * 它带 `com.oplus.permission.safe.SECURITY` 保护，普通 startActivity 会被拦
     * （日志里是 Permission Denial: ... requires com.oplus.permission.safe.SECURITY），
     * 所以先用 root 的 `am start`，不行再退回普通调用。
     * 类名按桌面版本依次试。
     */
    private fun openTaskbarSettings() {
        val names = listOf(
            "com.android.launcher.settings.LauncherTaskbarSettingActivity",
            "com.android.launcher.settings.TaskbarSettingActivity",
            "com.android.launcher.settings.SettingsActivity"
        )
        Thread {
            for (name in names) {
                if (su("am start -n " + Cfg.LAUNCHER_PKG + "/" + name) == 0) return@Thread
            }
            var ok = false
            for (name in names) {
                try {
                    startActivity(
                        Intent().apply {
                            component = ComponentName(Cfg.LAUNCHER_PKG, name)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                    ok = true
                    break
                } catch (t: Throwable) {
                    // 没这个类，或被安全权限拦住，换下一个
                }
            }
            if (!ok) {
                runOnUiThread { ui.message = getString(R.string.toast_tb_settings_missing) }
            }
        }.start()
    }

    private fun openLauncherAppInfo() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + Cfg.LAUNCHER_PKG)
                )
            )
        } catch (ignored: Throwable) {
        }
    }

    companion object {
        private const val STATE_PAGE = "page"

        private fun su(cmd: String): Int = try {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
            if (!p.waitFor(8, TimeUnit.SECONDS)) {
                p.destroy()
                -1
            } else {
                p.exitValue()
            }
        } catch (t: Throwable) {
            -1
        }
    }
}
