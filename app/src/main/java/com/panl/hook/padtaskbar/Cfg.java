package com.panl.hook.padtaskbar;

/** 设置页与 Hook 共用的常量。配置存放在 Settings.System，桌面进程可直接读取。 */
public final class Cfg {
    private Cfg() {}

    public static final String LAUNCHER_PKG = "com.android.launcher";

    public static final String K_ENABLED = "padtaskbar_enabled";   // 1 = 启用自定义尺寸
    public static final String K_HEIGHT = "padtaskbar_height_dp";  // 任务栏高度
    public static final String K_ICON = "padtaskbar_icon_dp";      // 图标大小
    public static final String K_TOUCH = "padtaskbar_touch_dp";    // 触控区大小（宽、高同值）

    public static final String K_FORCE_PHONE = "padtaskbar_force_phone"; // 1 = 手机强制开启任务栏
    public static final String K_HIDE_HANDLE = "padtaskbar_hide_handle"; // 1 = 隐藏手势指示条

    /** 桌面图标的 activity-alias 组件名后缀（隐藏图标 = 禁用这个组件，不走 Settings）。 */
    public static final String LAUNCHER_ALIAS = "LauncherAlias";

    /**
     * 「桌面图标刷新令牌」：设置页每次改隐藏开关就 +1。
     *
     * 桌面进程在 onResume 里比对它，发现变了就调 `LauncherModel.forceReload()` 重载图标。
     * 组件启用状态变化系统未必通知到 ColorOS 桌面（实测图标不跟随），所以这里自己推一把。
     */
    public static final String K_ICON_REFRESH = "padtaskbar_icon_refresh";

    /** 1 = 任务栏模糊背景（悬浮 / 常驻都生效）。 */
    public static final String K_BLUR = "padtaskbar_blur";
    /** 模糊深度 0–100，换算成 ColorOS 的模糊半径（px）。 */
    public static final String K_BLUR_DEPTH = "padtaskbar_blur_depth";

    /**
     * Dock 栏（桌面底栏）圆角：开关 + 数值（dp）。
     * 开关关闭时完全不介入，保持原版（高度一半的胶囊）。
     */
    public static final String K_RADIUS_DOCK_ON = "padtaskbar_radius_dock_on";
    public static final String K_RADIUS_DOCK = "padtaskbar_radius_dock_dp";

    /** 桌面 Dock 栏触点光效：1 = 开启（默认），0 = 关闭。 */
    public static final String K_DOCK_GLOW = "padtaskbar_dock_glow";
    public static final int DEF_DOCK_GLOW = 1;

    /** 设置页主题：0 = Material 3 Expressive，1 = PUI。 */
    public static final String K_THEME = "padtaskbar_theme";

    /** 系统桌面自己的「在应用底部显示任务栏」总开关（Settings.System，0 / 1）。 */
    public static final String K_LAUNCHER_TASKBAR = "enable_launcher_taskbar";

    /**
     * 长按菜单里的「任务栏设置」入口开关（Settings.System，默认 1）。
     *
     * ROM 在部分升级 / 数据迁移路径下会把它写成 0，表现就是长按桌面图标后
     * 菜单里少了「任务栏设置」这一项。只有 0 才会关，写 1 就恢复。
     */
    public static final String K_TOOLS_LONG_PRESS = "enable_launcher_tools_longpress_entry";

    /** 悬浮（浮窗）任务栏入口开关（Settings.System，默认 1），被写成 0 后上滑就不再出悬浮栏。 */
    public static final String K_TOOLS_TRANSIENT = "enable_launcher_tools_transient_entry";

    /**
     * 任务栏显示方式（模块自己接管，不用 ROM 那个坏掉的 key）。
     *
     * 1 = 悬浮（transient，手势导航时自动隐藏、底部上滑呼出）
     * 0 = 常驻（persistent，一直贴在底部、占用布局空间）
     * -1 / 不存在 = 跟随 ROM 原逻辑
     *
     * 为什么要自己存：17.5.5 里 ROM 那条链路是断的——
     * 设置页调 {@code enableSetting} → {@code Settings.System.putInt("enable_launcher_tools_transient_entry", v)}
     * 写入被 SettingsProvider 拦掉（连 root 都写不进去，值永远是 1）；
     * 而桌面读取时 {@code SettingsCache.updateValue} 因为 uri 没有 content:// 前缀，
     * 走的是 {@code Settings.Secure.getInt}，读的又是另一个地方。
     * 写 System、读 Secure、System 还锁死，三件事叠一起，怎么切都不会有反应。
     */
    public static final String K_TRANSIENT = "padtaskbar_transient";
    /**
     * 系统自己的「任务栏显示方式」键（0 = 常驻，1 = 悬浮）。
     *
     * 17.5.5 的 Pad 设置页没有这一项，但键还在、值也还在用；模块没设置过时
     * 就跟随它，这样用户哪天在别处改过，模块不会硬把值盖掉。
     */
    public static final String K_ROM_TRANSIENT = "enable_launcher_tools_transient_entry";
    public static final int TRANSIENT_UNSET = -1;
    public static final int TRANSIENT_FLOATING = 1;
    public static final int TRANSIENT_PERSISTENT = 0;

    public static final int MIN = 20;
    public static final int MAX = 100;

    // 原版数值（dp）
    public static final int DEF_HEIGHT = 44;
    public static final int DEF_ICON = 26;
    public static final int DEF_TOUCH = 42;

    // 模糊深度：0–100，默认 50（约等于 80 px 模糊半径）
    public static final int BLUR_MIN = 0;
    public static final int BLUR_MAX = 100;
    public static final int DEF_BLUR_DEPTH = 50;
    /** 深度 1 对应多少 px 的模糊半径。100 → 160 px。 */
    private static final float BLUR_PX_PER_DEPTH = 1.6f;

    public static int clamp(int v) {
        return Math.max(MIN, Math.min(MAX, v));
    }

    public static int clampBlur(int v) {
        return Math.max(BLUR_MIN, Math.min(BLUR_MAX, v));
    }

    /** 模糊深度（0–100）→ ColorOS 背景模糊半径（px）。 */
    public static int blurRadiusPx(int depth) {
        return Math.round(clampBlur(depth) * BLUR_PX_PER_DEPTH);
    }

    // 圆角：0–100 dp（含两端）
    /** 圆角程度下限：50%（再小就和原版胶囊差别太大，也没有实际意义）。 */
    public static final int RADIUS_MIN = 50;
    public static final int RADIUS_MAX = 100;
    /** Dock 圆角默认 100% = 高度一半的胶囊，也就是原版样子。 */
    public static final int DEF_RADIUS_DOCK = 100;

    /** 圆角数值一律夹到 [0, 100]。 */
    public static int clampRadius(int v) {
        return Math.max(RADIUS_MIN, Math.min(RADIUS_MAX, v));
    }

    /**
     * 圆角程度（0–100）→ 实际半径 px。
     * 100% 正好等于「高度 / 2」，也就是两端半圆的胶囊；再大在几何上没有意义，
     * 所以滑块按「占高度一半的比例」来映射，0–100 全程都有变化。
     */
    public static float radiusPx(int percent, float heightPx) {
        return (clampRadius(percent) / 100f) * (heightPx / 2f);
    }
}
