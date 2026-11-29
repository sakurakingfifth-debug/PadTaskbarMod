package com.panl.hook.padtaskbar

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 设置页的全部状态。Compose 直接读这些 snapshot state 触发重组，
 * Activity 负责把值读进来、把回调挂上去。
 */
class UiState {

    // 开关
    var enabled by mutableStateOf(false)
    var forcePhone by mutableStateOf(false)
    var hideHandle by mutableStateOf(false)
    /**
     * 任务栏常驻：true = 应用内始终显示整条通栏任务栏，false = 跟随系统的悬浮样式。
     *
     * 写的是模块自己的 [Cfg.K_TRANSIENT]；桌面进程里由 `DisplayController.isTransientTaskbar`
     * 的 hook 读这个值决定用哪套布局，所以要重启桌面才生效。
     */
    var persistent by mutableStateOf(false)
    /**
     * 是否隐藏本应用的桌面图标。
     *
     * 和别的开关不同，它**不走 Settings、也不需要「保存」**：直接改 `LauncherAlias`
     * 这个 activity-alias 的启用状态，点一下立即生效。这里只是给界面用的镜像值。
     */
    var hideIcons by mutableStateOf(false)
    var blur by mutableStateOf(false)
    /** 桌面 Dock 栏触点光效，默认开。 */
    var dockGlow by mutableStateOf(true)

    // 尺寸（dp）
    var height by mutableIntStateOf(Cfg.DEF_HEIGHT)
    var icon by mutableIntStateOf(Cfg.DEF_ICON)
    var touch by mutableIntStateOf(Cfg.DEF_TOUCH)

    // Dock 圆角（百分比）
    var radiusOn by mutableStateOf(false)
    var radius by mutableIntStateOf(Cfg.DEF_RADIUS_DOCK)

    // 状态卡
    var granted by mutableStateOf(false)
    var statusTitle by mutableStateOf("")
    var statusBody by mutableStateOf("")
    var version by mutableStateOf("")

    /**
     * 当前安装包的 versionName（不含「Version」前缀），用来和 Release tag 比大小。
     * [version] 是给人看的那一行（`版本 2.87 (188)`），这个是给 [Update.isNewer] 用的。
     */
    var currentVersion by mutableStateOf("")

    // 关于
    /** 「软件更新」那一行的副标题：当前版本号 + 提示。真正检查在独立页里做。 */
    var updateSummary by mutableStateOf("")

    // 主题风格
    var theme by mutableStateOf(AppThemeStyle.EXPRESSIVE)

    /** 点选主题时的触点（根坐标），用于「从这一点展开」的切换动画。 */
    var themeRevealOrigin by mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)

    // 当前页（0 = 尺寸与圆角，1 = 其他设置）
    var page by mutableIntStateOf(0)

    // 一次性提示
    var message by mutableStateOf<String?>(null)

    // 回调（由 Activity 挂载）
    var onSaveRestart: (() -> Unit)? = null
    var onSave: (() -> Unit)? = null
    var onReset: (() -> Unit)? = null
    var onForceStop: (() -> Unit)? = null
    var onGrant: (() -> Unit)? = null
    /** 隐藏 / 恢复桌面图标：立即改组件启用状态，不经过「保存」。 */
    var onHideIcons: ((Boolean) -> Unit)? = null

    /** 打开 GitHub 仓库。 */
    var onOpenGithub: (() -> Unit)? = null
    /** 打开「软件更新」独立页。 */
    var onOpenUpdate: (() -> Unit)? = null
    /** 打开系统自带的「任务栏」设置页（悬浮 / 常驻、显示内容都在那儿）。 */
    var onOpenTaskbarSettings: (() -> Unit)? = null
}
