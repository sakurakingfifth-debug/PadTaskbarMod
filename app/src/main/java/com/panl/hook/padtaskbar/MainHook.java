package com.panl.hook.padtaskbar;

import android.content.ContentResolver;
import android.content.Context;
import android.content.res.Resources;
import android.net.Uri;
import android.provider.Settings;

import java.util.HashMap;
import java.util.HashSet;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 系统桌面（com.android.launcher）Pad 任务栏：显示「悬浮 / 常驻」选择项，并让所选值真正生效。
 *
 * 原版限制有两处（均由 AppFeatureUtils.isTablet() 触发）：
 * 1. LauncherTaskbarSettingFragment.initPreference：Pad 上把 key_taskbar_transient_state 菜单 setVisible(false)。
 * 2. TaskbarSettingsConfig.isTaskbarTransientState：Pad + 手势导航时，若存的值是「常驻」，
 *    会被强制改写为悬浮。
 */
public class MainHook implements IXposedHookLoadPackage {

    private static final String PKG = "com.android.launcher";
    private static final String TAG = "[PadTaskbarMod] ";

    /**
     * 版本横幅：每次注入先打这一行。
     *
     * 加它的原因很实际——之前排查「模块不生效」时，日志里的报错文本在 2.76 / 2.77 上一模一样，
     * 分不清手机里装的到底是哪一版。现在只要在 LSPosed 日志里搜 `v2.78`，
     * 看到哪一版就说明跑的是哪一版；看不到就说明 APK 根本没更新成功。
     * 改版本号时两边都要改（这里和 app/build.gradle）。
     */
    private static final String VERSION = "v3.04 (205)";

    /** 要接管的三类尺寸资源（原版：高 44dp、图标 26dp、触控区高 42dp）。 */
    private static final String[] N_HEIGHT = {"oplus_taskbar_height_normal"};
    private static final String[] N_ICON = {"oplus_taskbar_icon_size"};
    /** 触控区只改高度（上下方向）。宽度 oplus_taskbar_icon_touch_size 决定图标间距，保持原版不动。 */
    private static final String[] N_TOUCH = {"oplus_taskbar_icon_touch_size_height"};

    private static final int T_HEIGHT = 0, T_ICON = 1, T_TOUCH = 2;

    // 桌面进程内的配置缓存：进程启动后只读一次，修改后需重启系统桌面
    private static volatile boolean sLoaded;
    private static volatile boolean sEnabled;
    private static volatile boolean sForcePhone;
    private static volatile boolean sHideHandle;
    private static volatile boolean sBlur;
    private static volatile int sBlurDepth = Cfg.DEF_BLUR_DEPTH;
    private static volatile int sHeight = Cfg.DEF_HEIGHT, sIcon = Cfg.DEF_ICON, sTouch = Cfg.DEF_TOUCH;
    /** Dock 栏圆角：开关关闭时不介入（保持原版胶囊）。 */
    private static volatile boolean sRadiusDockOn;
    private static volatile int sRadiusDock = Cfg.DEF_RADIUS_DOCK;
    /** 圆角设置的刷新节流（设置页改了滑块后不必重启桌面）。 */
    private static volatile long sLastRadiusCfgAt;
    /** 17.5.5 起 ROM 用「高度 × 常量」算圆角，常量从 OplusHotseat 的静态字段读，读不到按 0.5。 */
    private static volatile float sDockSmoothFactor;
    /** 底栏背景的实测高度（px）：圆角百分比按它换算，别用 View 高度。 */
    private static volatile float sDockBgHeightPx;
    /** 17.5.5 的可见性接口节流（MultiValueAlpha 的 set 会触发重绘，不能每帧调）。 */
    private static volatile long sLastVisibleAt;

    /** 桌面底栏模糊：只在 OplusHotseat 自己的方法里放行几个判断，作用域靠这个标记限定。 */
    private static final ThreadLocal<Boolean> sInDockBg = new ThreadLocal<>();
    /** 正在执行 ROM 自己的 setDockerBackground（可能是主题切换 / 壁纸亮度变化触发的）。 */
    private static final ThreadLocal<Boolean> sInSeatBuild = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> sSeatBuildPrev = new ThreadLocal<>();
    /** 已经建好的底栏背景不是模糊层时，重新走一次 ROM 流程的节流 / 次数（每个 Dock 视图一份）。 */
    private static volatile long sUpgradeAt;
    private static volatile int sUpgradeTries;
    private static volatile java.lang.ref.WeakReference<android.view.View> sUpgradeSeat;
    /** 主题（深浅色）变了：下一次绘制强制让 ROM 用新颜色重建模糊背景。 */
    private static volatile boolean sThemeDirty;
    private static volatile ClassLoader sLoader;
    /** 底栏（Dock）自己的模糊控制器实例，用来精确限定圆角修改的作用域。 */
    private static volatile Object sDockBlurProp;
    /** 兜底背景的节流，避免每帧重建。 */
    private static volatile long sLastFallbackAt;
    private static volatile int sFallbackCount;
    /** 兜底设上去的那个背景 drawable：还在用就只改圆角，不重建。 */
    private static volatile java.lang.ref.WeakReference<android.graphics.drawable.Drawable> sFallbackDrawable;
    /** 兜底背景当前生效的圆角 px / 上次同步时间。 */
    private static volatile float sFallbackRadiusPx = -1f;
    private static volatile long sLastRetuneAt;
    /** 底栏 View 的弱引用 + 设置监听是否已挂，用来做到「拖滑块即时生效」。 */
    private static volatile java.lang.ref.WeakReference<android.view.View> sDockView;
    private static volatile boolean sRadiusObserver;
    /** 让桌面自己建背景的尝试次数 / 时间（失败时不能每帧都试，setDockerBackground 里有 Canvas、Paint 等开销）。 */
    private static volatile long sLastBuildAt;
    private static volatile int sBuildAttempts;
    /** 诊断日志去重，每条只打一次，避免刷屏。 */
    private static final HashSet<String> sLogged = new HashSet<>();
    /** 悬浮/常驻读取日志的节流（切换时可能被调用几十次）。 */
    private static volatile long sTransientLogAt;
    /**
     * 当前的显示方式（{@link Cfg#K_TRANSIENT}），500ms 节流缓存。
     *
     * 桌面读这个值的频率很高（每次布局都可能问），直接读 Settings 有 Binder 开销，
     * 所以缓存在这里；设置页改完最多半秒后生效。
     */
    private static volatile int sTransientMode = Cfg.TRANSIENT_UNSET;
    private static volatile long sTransientModeAt;
    /** 任务栏收起状态机的属性持有者（TaskbarStashController$StatePropertyHolder），用来强制展开。 */
    private static volatile Object sStashHolder;

    /** 上次看到的「桌面图标刷新令牌」；-1 = 还没读过，第一次只记录不重载。 */
    private static volatile int sIconRefreshSeen = -1;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!PKG.equals(lp.packageName)) return;
        ClassLoader cl = lp.classLoader;
        sLoader = cl;
        XposedBridge.log(TAG + "===== " + VERSION + " 注入 com.android.launcher =====");
        StringBuilder sb = new StringBuilder();
        sb.append(runHook("Config", cl, this::hookConfig) ? "config=ok " : "config=FAIL ");
        sb.append(runHook("Persistent", cl, this::hookPersistent) ? "persist=ok " : "persist=FAIL ");
        sb.append(runHook("DestroyGuard", cl, this::hookTaskbarDestroyGuard) ? "destroy=ok " : "destroy=FAIL ");
        sb.append(runHook("SettingsPage", cl, this::hookSettingsPage) ? "settings=ok " : "settings=skip ");
        sb.append(runHook("Size", cl, this::hookSize) ? "size=ok " : "size=FAIL ");
        sb.append(runHook("PhoneForce", cl, this::hookPhoneForce) ? "phone=ok " : "phone=FAIL ");
        sb.append(runHook("TaskbarDiag", cl, this::hookTaskbarDiag) ? "diag=ok " : "diag=FAIL ");
        sb.append(runHook("PhoneCreate", cl, this::hookPhoneForceCreate) ? "create=ok " : "create=FAIL ");
        sb.append(runHook("HideHandle", cl, this::hookHideHandle) ? "handle=ok " : "handle=FAIL ");
        sb.append(runHook("DockBlur", cl, this::hookDockBlur) ? "dock=ok " : "dock=FAIL ");
        sb.append(runHook("IconRefresh", cl, this::hookIconRefresh) ? "icon=ok" : "icon=skip");
        // 汇总一行，排查时不用在几十行日志里对数
        XposedBridge.log(TAG + "装载结果 " + VERSION + ": " + sb);
    }

    /** 一步 hook 的函数式接口，用来统一 try/catch 和汇总。 */
    private interface HookStep {
        void run(ClassLoader cl) throws Throwable;
    }

    /** 跑一步 hook：失败只记一行日志，不影响后面的步骤；返回值给汇总行用。 */
    private boolean runHook(String name, ClassLoader cl, HookStep step) {
        try {
            step.run(cl);
            return true;
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook" + name + " failed: " + t);
            return false;
        }
    }

    /**
     * 当前是否开启 Dock 触点光效。
     *
     * 300ms 节流地重读一次 Settings：设置页改了开关，不用重启桌面就能即时生效。
     */
    private static boolean dockGlowOn() {
        final long now = android.os.SystemClock.uptimeMillis();
        if (now - sGlowCheckedAt > 300L) {
            sGlowCheckedAt = now;
            try {
                if (sApp == null) {
                    final Class<?> at = Class.forName("android.app.ActivityThread");
                    sApp = (android.content.Context) at.getMethod("currentApplication").invoke(null);
                }
                if (sApp != null) {
                    sDockGlowOn = android.provider.Settings.System.getInt(
                            sApp.getContentResolver(), Cfg.K_DOCK_GLOW, Cfg.DEF_DOCK_GLOW) == 1;
                }
            } catch (Throwable ignored) {
            }
        }
        // 3.01：光效只认自己的开关。以前还要求「启用自定义尺寸」那个总闸，
        // 用户只想要底栏效果时会被那个开关一起掐死。
        return sDockGlowOn && ensureLoaded();
    }

    private static boolean blurOn() {
        // 底栏模糊只认自己的开关（sBlur 已经在 load 时跟「手机强制开启任务栏」做过与）。
        return ensureLoaded() && sBlur;
    }

    /** 底栏这套（模糊 / 圆角）要不要介入：两个子项里任意一个开着就接管。 */
    private static boolean dockOn() {
        return ensureLoaded() && (sBlur || sRadiusDockOn);
    }

    // ==================== 悬浮 / 常驻 ====================

    /**
     * 当前生效的「任务栏显示方式」：1 = 悬浮，0 = 常驻，-1 = 不知道（跟随 ROM）。
     *
     * 2.95 起「任务栏显示方式」完全交给系统桌面自己的任务栏设置页：
     * `enable_launcher_tools_transient_entry` 是那一页写的键，模块只读不写。
     * 模块旧版本留下的 `padtaskbar_transient` 只在这个键读不到时兜底。
     *
     * 500ms 节流；值一变就顺手推给任务栏状态机。
     */
    private static int transientMode() {
        // 3.01：「启用自定义尺寸」只管尺寸，不再当总开关用。
        // 这里改看「手机强制开启任务栏」——模块不建任务栏时就不该去动收起状态机。
        if (!ensureLoaded()) return Cfg.TRANSIENT_UNSET;
        if (!sForcePhone) {
            if (sTransientMode != Cfg.TRANSIENT_UNSET) {
                sTransientMode = Cfg.TRANSIENT_UNSET;
                pushStashState();
            }
            return Cfg.TRANSIENT_UNSET;
        }
        final long now = android.os.SystemClock.uptimeMillis();
        if (now - sTransientModeAt > 500L) {
            sTransientModeAt = now;
            try {
                if (sApp == null) {
                    try {
                        sApp = (android.content.Context) XposedHelpers.callStaticMethod(
                                XposedHelpers.findClass("android.app.ActivityThread", null),
                                "currentApplication");
                    } catch (Throwable ignored) { }
                }
                if (sApp != null) {
                    final android.content.ContentResolver cr = sApp.getContentResolver();
                    // 只认系统桌面自己那一页写的键（悬浮 = 1 / 常驻 = 0）。
                    // 模块自己的 padtaskbar_transient 已废弃，绝不能再拿它盖掉系统设置。
                    int m = readInt(cr, Cfg.K_ROM_TRANSIENT);
                    if (m != Cfg.TRANSIENT_FLOATING && m != Cfg.TRANSIENT_PERSISTENT) {
                        m = Cfg.TRANSIENT_UNSET;
                    }
                    if (m != sTransientMode) {
                        sTransientMode = m;
                        pushStashState();
                    }
                } else {
                    // 读不到就下次再试，别把「读失败」缓存 500ms
                    sTransientModeAt = 0L;
                }
            } catch (Throwable t) {
                sTransientModeAt = 0L;
            }
        }
        return sTransientMode;
    }

    /** 让「显示方式」缓存立刻失效：系统设置页刚写完键就触发重建，别让重建读到旧值。 */
    private static void invalidateTransientCache() {
        sTransientModeAt = 0L;
    }

    /** 依次在 System / Secure / Global 里找一个整数值，都没有就返回 -1。 */
    private static int readInt(android.content.ContentResolver cr, String key) {
        try {
            return Settings.System.getInt(cr, key);
        } catch (Throwable ignored) { }
        try {
            return Settings.Secure.getInt(cr, key);
        } catch (Throwable ignored) { }
        try {
            return Settings.Global.getInt(cr, key);
        } catch (Throwable ignored) { }
        return Cfg.TRANSIENT_UNSET;
    }

    /**
     * 切回「悬浮」时，用状态机当前的 flags 重新 apply 一次，恢复原版的自动收起。
     *
     * 常驻方向不在这里做任何事：常驻布局由 `DisplayController.isTransientTaskbar`
     * 返回 false 决定，收起/展开全交给桌面自己（这样输入法、沉浸才会正常让位）。
     */
    private static void pushStashState() {
        final Object holder = sStashHolder;
        if (holder == null) return;
        // 没在强制建栏时不要再去动状态机。
        if (!sForcePhone) return;
        if (sTransientMode == Cfg.TRANSIENT_PERSISTENT) return; // 常驻：不干预状态机，交给 flag 白名单
        try {
            final Object ctl = XposedHelpers.getObjectField(holder, "this$0");
            final long flags = XposedHelpers.getLongField(ctl, "mState");
            XposedHelpers.callMethod(holder, "setState", 0f, flags, 0L, Boolean.TRUE);
            XposedBridge.log(TAG + "显示方式 -> 悬浮（自动收起）");
        } catch (Throwable t) {
            logOnce("stash_push", "推送显示方式失败: " + t);
        }
    }

    private static void logOnce(String key, String msg) {
        synchronized (sLogged) {
            if (!sLogged.add(key)) return;
        }
        XposedBridge.log(TAG + msg);
    }

    /** 上一次看到的收起状态位图；只在变化时打一行，避免每帧刷屏。 */
    private static volatile long sLastStashFlags = Long.MIN_VALUE;

    private static void logStashFlags(Object o) {
        if (!(o instanceof Long)) return;
        final long f = (Long) o;
        if (f == sLastStashFlags) return;
        sLastStashFlags = f;
        XposedBridge.log(TAG + "stash flags=" + f + " (" + Long.toBinaryString(f) + ")");
    }

    /** 悬浮/常驻读取日志：桌面读这个值的次数不少，按 1 秒节流，避免刷屏。 */
    private static void logTransient(String what) {
        final long now = android.os.SystemClock.uptimeMillis();
        if (now - sTransientLogAt < 1000L) return;
        sTransientLogAt = now;
        XposedBridge.log(TAG + "isTaskbarTransientState: " + what);
    }

    /** 前若干次读取原样打出来，用来确认建任务栏那一刻模块值是否已就绪。 */
    private static final java.util.concurrent.atomic.AtomicInteger sTransientCalls =
            new java.util.concurrent.atomic.AtomicInteger();

    private static void logTransientCall(int mine, boolean result) {
        final int n = sTransientCalls.incrementAndGet();
        if (n > 8) return;
        final String why;
        if (mine >= 0) {
            why = "";
        } else if (!sLoaded) {
            why = "（配置未就绪，走 ROM）";
        } else if (!sForcePhone) {
            why = "（没开「手机强制开启任务栏」，走 ROM）";
        } else {
            why = "（没有设置过显示方式，走 ROM）";
        }
        XposedBridge.log(TAG + "isTransientState#" + n + " mine=" + mine
                + " -> " + result + why);
    }

    private static String name(Object o) {
        return o == null ? "null" : o.getClass().getName();
    }

    // ==================== 跨版本兼容小工具 ====================

    /**
     * 按候选名依次找类，返回第一个能加载的。
     *
     * 桌面每次大版本更新都会重命名或混淆一部分类（17.5.4 把
     * `com.android.common.util.ScreenUtils` 整个混淆成了 `wn9`），
     * 所以目标类一律走候选列表，别写死一个名字。
     */
    private static Class<?> findFirstClass(ClassLoader cl, String... names) {
        for (String n : names) {
            try {
                return XposedHelpers.findClass(n, cl);
            } catch (Throwable ignored) {
                // 试下一个候选
            }
        }
        return null;
    }

    /** 同上，找不到只记一条日志并返回 null（给「缺了也不该让整组 hook 挂掉」的可选项用）。 */
    private static Class<?> findOptional(ClassLoader cl, String what, String... names) {
        Class<?> c = findFirstClass(cl, names);
        if (c == null) {
            StringBuilder sb = new StringBuilder();
            for (String n : names) {
                if (sb.length() > 0) sb.append(" / ");
                sb.append(n);
            }
            XposedBridge.log(TAG + "skip " + what + "（这个版本没有：" + sb + "）");
        }
        return c;
    }

    /**
     * 找「底栏机型判断」那个工具类（原 ScreenUtils）。
     *
     * <p>混淆名每个版本都换，而且**旧名字会被别的类复用**：17.6.3 上直接按名字拿到的 zn9
     * 不是这个类，于是 isFoldScreenExpanded / d 的 hook 全是 0，模糊闸门根本没人放行。
     * 这里按「有静态 boolean j() / d() / isFoldScreenExpanded()」来确认，拿错名字就继续往后找。
     */
    private static Class<?> findDockFeatureClass(ClassLoader cl) {
        for (String n : new String[]{"com.android.common.util.ScreenUtils",
                "sp9", "zn9", "bo9", "wn9"}) {
            Class<?> c;
            try {
                c = XposedHelpers.findClass(n, cl);
            } catch (Throwable ignored) {
                continue;
            }
            boolean ok = false;
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (!java.lang.reflect.Modifier.isStatic(m.getModifiers())) continue;
                if (m.getParameterCount() != 0 || m.getReturnType() != boolean.class) continue;
                String nm = m.getName();
                if ("j".equals(nm) || "d".equals(nm) || "isFoldScreenExpanded".equals(nm)) {
                    ok = true;
                    break;
                }
            }
            if (ok) {
                XposedBridge.log(TAG + "dock feature class = " + n);
                return c;
            }
        }
        return null;
    }

    /** 在类上 hook 第一个存在的方法名，返回挂上的个数（方法名同样可能随版本变）。 */
    private static int hookFirstMethod(Class<?> cls, String[] names, XC_MethodHook cb) {
        if (cls == null) return 0;
        for (String n : names) {
            int c = XposedBridge.hookAllMethods(cls, n, cb).size();
            if (c > 0) return c;
        }
        return 0;
    }

    // ==================== 桌面底栏模糊背景 ====================

    private static boolean inDockBg() {
        return Boolean.TRUE.equals(sInDockBg.get()) || Boolean.TRUE.equals(sInSeatBuild.get());
    }

    /**
     * 这个 drawable 是不是「真的模糊层」。
     *
     * <p>17.6.3 上 ROM 会先建一个纯色 {@code GradientDrawable} 兜底，之后即使模糊条件成立也不会自己换掉
     * （{@code setDockerBackground} 只在 mDockerBackgroundDrawable 为 null 时才被调）。
     * 纯色在亮色主题下看着像磨砂，到了深色主题就是一块死黑 —— 用户反馈的「暗色丢模糊」就是它。
     */
    private static boolean isBlurDrawable(Object d) {
        if (!(d instanceof android.graphics.drawable.Drawable)) return false;
        String n = d.getClass().getName();
        return n.contains("Blur") || n.contains("RenderEffect");
    }

    /** 进入「底栏背景」流程：这期间放行几个原本只对折叠屏 / 平板成立的判断。 */
    private static Boolean enterDock(boolean on) {
        Boolean prev = sInDockBg.get();
        sInDockBg.set(on);
        return prev;
    }

    private static void exitDock(Boolean prev) {
        if (prev == null) sInDockBg.remove();
        else sInDockBg.set(prev);
    }

    private static Object field(Object o, String n) {
        try {
            return XposedHelpers.getObjectField(o, n);
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean boolField(Object o, String n) {
        try {
            return XposedHelpers.getBooleanField(o, n);
        } catch (Throwable t) {
            return false;
        }
    }

    private static int intField(Object o, String n, int def) {
        try {
            return XposedHelpers.getIntField(o, n);
        } catch (Throwable t) {
            return def;
        }
    }

    private static void setBoolField(Object o, String n, boolean v) {
        try {
            XposedHelpers.setBooleanField(o, n, v);
        } catch (Throwable t) {
            logOnce("set_" + n, "dock: set " + n + " failed: " + t);
        }
    }

    /**
     * 按「方法名 + 参数个数」找静态方法再调用。
     * ColorOS 里同一个名字常有多个重载（BlurBaseFactory.prepareBlurBase 就有两个），
     * 用 XposedHelpers 按类型匹配容易 NoSuchMethodError，这里逐个试，谁不报错就用谁。
     */
    private static Object callStaticLoose(Class<?> c, String method, Object... args) {
        for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
            if (!m.getName().equals(method) || m.getParameterCount() != args.length) continue;
            try {
                m.setAccessible(true);
                Object r = m.invoke(null, args);
                if (r != null) return r;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /**
     * 给桌面首页底部那条图标栏（OplusHotseat 的 docker 背景）加上和 Pad 一样的毛玻璃。
     *
     * 原版在手机上有四道拦截（按执行顺序）：
     * 0. OplusHotseat.onDraw：只有 AppFeatureUtils.isFoldScreen() 为 true 才会调 updateDockerBgIfNecessary()。
     *    手机不是折叠屏 → 这个方法在手机上永远不执行，背景自然永远不会被创建。
     *    （这才是 1.6 / 1.7 完全没效果的根因：之前一直在改它下面的判断，入口根本没进来。）
     * 1. updateDockerBgIfNecessary()：只有 ScreenUtils.isFoldScreenExpanded() 为 true 才保留背景，
     *    否则把 mDockerBackgroundDrawable 置空、setBackground(null)。
     * 2. setDockerBackground()：只有 OplusBlurProperties.isSupportNewBlur(ctx) 为 true 才走模糊分支，
     *    否则用 ExpandUtils.getHotseatNormalBgDrawable 的纯色图。
     * 3. mBackgroundVisible 恒为 false，setDockerBackground 末尾会把 drawable 的 alpha 设成 0，
     *    onDraw 里 alpha == 0 直接跳过绘制 —— 于是「有 drawable 但看不见」。
     *
     * 所以这里不再去改入口判断（isFoldScreen 是全局的，改成 true 会把桌面当折叠屏，布局会乱），
     * 而是在 onDraw 之前自己把 updateDockerBgIfNecessary() 调一次，其余判断用 ThreadLocal 限定放行。
     */
    private void hookDockBlur(ClassLoader cl) {
        final Class<?> seat = XposedHelpers.findClass("com.android.launcher3.OplusHotseat", cl);
        // 17.5.4 起 ScreenUtils 被混淆成 wn9（类里还留着 "ScreenUtils" 字符串常量），
        // 判断折叠屏展开的方法也从 isFoldScreenExpanded 变成了 j()。
        // 17.5.5 的类名又换过一次：bo9 → zn9（方法还是 j）。这类混淆名每个版本都会变，只能往候选里加。
        // 17.6.3 又换了一次名：zn9 -> sp9（默认包里的 sp9）。
        // 注意：混淆名会**跨版本复用**，17.6.3 里也存在一个叫 zn9 的类，但它已经不是这个工具类了 ——
        // 直接 findClass("zn9") 会拿到一个没有 j()/d() 的类，hook 数全是 0（3.02 实测就是这样）。
        // 所以按「有没有静态 boolean j()/d()/isFoldScreenExpanded()」来验证候选。
        final Class<?> screenUtils = findDockFeatureClass(cl);
        if (screenUtils == null) {
            XposedBridge.log(TAG + "skip dock 折叠屏判断（候选类都没有 j/d："
                    + "com.android.common.util.ScreenUtils / sp9 / zn9 / bo9 / wn9）");
        }
        final Class<?> propsCompanion = XposedHelpers.findClass(
                "com.android.launcher3.uioverrides.states.blurdrawable.OplusBlurProperties$Companion", cl);
        final Class<?> propsClass = XposedHelpers.findClass(
                "com.android.launcher3.uioverrides.states.blurdrawable.OplusBlurProperties", cl);

        // 拦截 2：让底栏走模糊分支（只影响底栏流程，不去动全局的 system_material_blur_enable）
        XC_MethodReplacement yesInDock = new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam p) throws Throwable {
                if (blurOn() && inDockBg()) {
                    logOnce("force_" + p.method.getName(), "dock: " + p.method.getName() + " -> true (forced)");
                    return Boolean.TRUE;
                }
                return XposedBridge.invokeOriginalMethod(p.method, p.thisObject, p.args);
            }
        };
        int n1 = XposedBridge.hookAllMethods(propsCompanion, "isSupportNewBlur", yesInDock).size();
        // 拦截 1：让"折叠屏展开"这个判断在底栏流程里放行，否则背景会被直接删掉
        int n2 = hookFirstMethod(screenUtils, new String[]{"isFoldScreenExpanded", "j"}, yesInDock);
        // 拦截 1.5（17.6.3 新增的第二道闸）：`setDockerBackground` 现在要求
        //   isSupportNewBlur() && sp9.d()   // 17.5.4 里这个类是 wn9
        // sp9.d() = j() || zy.B1()，手机上恒 false —— 于是哪怕 isSupportNewBlur 被放行，
        // 也只建纯色 GradientDrawable（日志里 blurProp=null 就是它）。深色主题下纯色是死黑，
        // 看上去就是「悬浮栏的模糊丢了」。这里在底栏建背景期间把它也按成 true。
        final XC_MethodReplacement dockerGate = new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam p) throws Throwable {
                if (blurOn() && inDockBg()) {
                    logOnce("force_" + p.method.getName() + "_gate",
                            "dock: " + p.method.getName() + " (dock bg gate) -> true (forced)");
                    return Boolean.TRUE;
                }
                return XposedBridge.invokeOriginalMethod(p.method, p.thisObject, p.args);
            }
        };
        int n10 = screenUtils == null ? 0
                : XposedBridge.hookAllMethods(screenUtils, "d", dockerGate).size();

        // 诊断：到底是谁没建出模糊层（BlurBaseFactory 按 sys.unirender 分派到两套实现）。
        // 只在底栏流程里打，一次性，不影响正常使用。
        int n12 = 0;
        try {
            XC_MethodHook prepLog = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    if (!inDockBg()) return;
                    logOnce("prep_" + p.method.getName(),
                            "dock: " + p.method.getName() + " -> " + name(p.getResult())
                                    + (p.getThrowable() == null ? "" : (" throw=" + p.getThrowable())));
                }
            };
            Class<?> bfs = XposedHelpers.findClassIfExists(
                    "com.android.launcher3.uioverrides.states.blurdrawable.BlurBaseFactory", cl);
            if (bfs != null) n12 += XposedBridge.hookAllMethods(bfs, "prepareBlurBase", prepLog).size();
            Class<?> rem = XposedHelpers.findClassIfExists(
                    "com.android.launcher3.uioverrides.states.blurdrawable.RenderEffectManager$Companion", cl);
            if (rem != null) n12 += XposedBridge.hookAllMethods(rem, "prepareBlur", prepLog).size();
            Class<?> obp = XposedHelpers.findClassIfExists(
                    "com.android.launcher3.uioverrides.states.blurdrawable.OplusBlurProperties$Companion", cl);
            if (obp != null) n12 += XposedBridge.hookAllMethods(obp, "prepareBlur", prepLog).size();
        } catch (Throwable t) {
            XposedBridge.log(TAG + "dock blur prep diag hook failed: " + t);
        }

        // 注意：`setBlurParams(int,int,int,int)` 的四个参数是
        // (blendMode, blendColor, mixColor, 未使用)，**没有模糊半径**。
        // 早期版本误把第 3 个参数当半径替换，实际改的是混合色 —— 一启用就把颜色写坏、背景变脏。
        // 模糊强度是 com.oplus.posteffect 的 OplusBlurParam 决定的系统级参数，桌面没有暴露按视图调节的入口，
        // 所以这里不做任何替换（1.27 起）。
        int n3 = 0;

        // 桌面自己的流程跑完后：保证背景可见（alpha 不是 0），并把 Dock 圆角改掉。
        // before 里打上「正在 ROM 建背景」的标记：17.6.3 里主题切换 / 壁纸亮度变化会由 ROM
        // 自己调这个方法，那种调用不在我们的 enterDock 里，两个闸门都会返回 false，
        // 结果就是「一换深色，模糊背景被纯色顶掉」。
        XC_MethodHook afterBuild = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                sSeatBuildPrev.set(sInSeatBuild.get());
                sInSeatBuild.set(Boolean.TRUE);
            }

            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                Boolean prev = sSeatBuildPrev.get();
                sSeatBuildPrev.remove();
                if (prev == null) sInSeatBuild.remove();
                else sInSeatBuild.set(prev);
                Object prop = field(p.thisObject, "mBlurProp");
                if (prop != null) sDockBlurProp = prop;
                if (blurOn()) forceDockAlpha(p.thisObject);
                applyDockRadius(prop, p.thisObject, true);
            }
        };
        int n4 = XposedBridge.hookAllMethods(seat, "setDockerBackground", afterBuild).size();
        int n5 = XposedBridge.hookAllMethods(seat, "updateBlurParams", afterBuild).size();

        // Dock 圆角的纯色分支：setDockerBackground 会用
        // ExpandUtils.getHotseatNormalBgDrawable(ctx, height / 2f) 建一个胶囊，第 2 个参数就是圆角半径。
        int n7 = 0;
        try {
            Class<?> eu = XposedHelpers.findClass("com.android.launcher3.hotseat.expand.ExpandUtils", cl);
            n7 = XposedBridge.hookAllMethods(eu, "getHotseatNormalBgDrawable", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    if (!ensureLoaded() || !sRadiusDockOn || p.args == null) return;
                    if (!(p.args.length > 1) || !(p.args[0] instanceof Context)) return;
                    if (!(p.args[1] instanceof Float)) return;
                    // 17.5.4 传的是「高度 / 2」，17.5.5 改成了「高度 × BACKGROUND_SMOOTH_CORNER_RADIUS_FACTOR」
                    // （0.44 / 0.26，不再是 0.5）。所以不能像以前那样直接 cap*2 当高度。
                    // 优先用实测的背景高度（最准），拿不到才按常量反推。
                    float cap = (Float) p.args[1];
                    float h = sDockBgHeightPx;
                    if (h <= 0f) {
                        float factor = dockSmoothFactor();
                        h = factor > 0.05f ? cap / factor : cap * 2f;
                    }
                    float px = Cfg.radiusPx(Cfg.clampRadius(sRadiusDock), h);
                    float half = h / 2f;
                    p.args[1] = Math.min(px, half);
                    logOnce("dockRadiusSolid", "dock: solid bg radius -> " + p.args[1] + "px (cap " + cap
                            + ", h=" + Math.round(h) + ")");
                }
            }).size();
        } catch (Throwable t) {
            XposedBridge.log(TAG + "dock radius (solid) hook failed: " + t);
        }

        // 17.5.5 的模糊分支把圆角写死在 ROM 里：
        //   setDockerBackground() → updateBlurParams(measuredHeight × BACKGROUND_SMOOTH_CORNER_RADIUS_FACTOR)
        // 半径只由机型常量决定，滑块完全不起作用 —— 17.5.4 走的是
        // ExpandUtils.getHotseatNormalBgDrawable 的纯色分支，所以以前那个 hook 还管用，
        // 到了 17.5.5 就「怎么拖都没反应」。这里把半径参数换掉，模糊层才会跟着滑块变。
        int n9 = 0;
        try {
            n9 = XposedBridge.hookAllMethods(seat, "updateBlurParams", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    if (!ensureLoaded()) return;
                    refreshDockRadiusCfg();
                    if (!sRadiusDockOn) return;
                    if (p.args == null || p.args.length < 1 || !(p.args[0] instanceof Float)) return;
                    float h = dockBgHeightPx(p.thisObject);
                    if (h <= 0f) return;
                    float px = Math.min(Cfg.radiusPx(Cfg.clampRadius(sRadiusDock), h), h / 2f);
                    p.args[0] = px;
                    logOnce("dockRadiusBlur", "dock: blur radius -> " + px + "px (h=" + Math.round(h) + ")");
                }
            }).size();
        } catch (Throwable t) {
            XposedBridge.log(TAG + "dock radius (blur) hook failed: " + t);
        }


        // 17.5.4 起「底栏背景该不该存在」的闸门换成了机型 feature（zn9.j），
        // onDraw 里还套了一层 uy.c1()。手机上这两处恒 false，于是 setDockerBackground
        // 从来不会被调用 —— 不只是圆角，连背景本身都不会被创建（日志里
        // mDockerBackgroundDrawable 永远是 null）。
        //
        // 以前靠「在 onDraw 前自己调一次 + ThreadLocal 放行判断」还能过，现在不行了：
        // 桌面自己的 onDraw 随后会再调一次，此时 ThreadLocal 已退出，j() 返回 false，
        // 于是把我们刚建好的背景 clearDockerBackground() 掉，同一帧就白干。
        //
        // 所以这里直接接管这个方法：模块开启时，没有背景就自己建（内部走 ROM 的
        // setDockerBackground，圆角/模糊都还是原厂逻辑），有背景就什么都不做。
        int n8 = 0;
        try {
            n8 = XposedBridge.hookAllMethods(seat, "updateDockerBgIfNecessary", new XC_MethodReplacement() {
                @Override
                protected Object replaceHookedMethod(MethodHookParam p) throws Throwable {
                    if (!ensureLoaded()) {
                        return XposedBridge.invokeOriginalMethod(p.method, p.thisObject, p.args);
                    }
                    refreshDockRadiusCfg();
                    // 模糊关掉、圆角开着时也得接管：ROM 的 clearDockerBackground() 会把
                    // mShortcutsAndWidgets 的背景一起 setBackground(null)，我们兜底设的胶囊
                    // 会被它每帧擦掉，表现就是「Dock 背景一闪一闪 / 圆角拖了没反应」。
                    if (!blurOn() && !sRadiusDockOn) {
                        return XposedBridge.invokeOriginalMethod(p.method, p.thisObject, p.args);
                    }
                    Object bg = field(p.thisObject, "mDockerBackgroundDrawable");
                    if (bg != null) {
                        // 已经有背景，但它是纯色兜底（不是模糊层），而模糊是开着的：
                        // 17.6.3 上 ROM 不会自己把它换掉，换主题后就是一块死黑。这里重建一次。
                        if (blurOn() && !isBlurDrawable(bg) && p.thisObject instanceof android.view.View
                                && allowUpgrade((android.view.View) p.thisObject)) {
                            rebuildDockBlur((android.view.View) p.thisObject);
                        }
                        return null;
                    }
                    // 建背景必须在「dock 流程内」，isSupportNewBlur / 折叠展开这两个判断才会被放行
                    final Boolean prev = enterDock(true);
                    try {
                        XposedHelpers.callMethod(p.thisObject, "setDockerBackground");
                        logOnce("buildDockerBg", "dock: 自主补建底栏背景（ROM 的机型闸门在手机上恒 false）"
                                + " -> " + name(field(p.thisObject, "mDockerBackgroundDrawable")));
                    } catch (Throwable t) {
                        logOnce("buildDockerBgFail", "dock: 补建底栏背景失败: " + t);
                    } finally {
                        exitDock(prev);
                    }
                    return null;
                }
            }).size();
        } catch (Throwable t) {
            XposedBridge.log(TAG + "dock updateDockerBgIfNecessary hook failed: " + t);
        }


        // 拦截 0：入口。onDraw 里原本只有折叠屏才会调 updateDockerBgIfNecessary，这里也替它调一次。
        // onDraw 不一定每帧都跑（ViewGroup 没背景时会被 WILL_NOT_DRAW 跳过），
        // 所以 dispatchDraw 也挂一份作为入口，两边共用同一份节流逻辑。
        XC_MethodHook drawHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                if (!dockOn()) return;
                dockDrawTick(p.thisObject);
            }
        };
        int n6 = XposedBridge.hookAllMethods(seat, "onDraw", drawHook).size()
                + XposedBridge.hookAllMethods(seat, "dispatchDraw", drawHook).size();

        // 深浅色切换：让下一帧重新问 ROM 要一次背景（blend 颜色按当前 uiMode 取）。
        // 不这样做的话，深色下可能一直沿用亮色时建的纯色层 —— 表现就是「一换深色，模糊没了」。
        int n11 = 0;
        try {
            n11 = XposedBridge.hookAllMethods(seat, "onConfigurationChanged", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    if (!dockOn()) return;
                    sThemeDirty = true;
                    sUpgradeTries = 0;
                    sUpgradeAt = 0;
                    if (p.thisObject instanceof android.view.View) {
                        ((android.view.View) p.thisObject).invalidate();
                    }
                    logOnce("themeDirty", "dock: 深浅色变化 -> 下一帧重建模糊背景");
                }
            }).size();
        } catch (Throwable t) {
            XposedBridge.log(TAG + "dock onConfigurationChanged hook failed: " + t);
        }

        // 构造后先把"可见"打开，并打一条汇总日志，方便一次日志定位到底卡在哪一步
        XposedBridge.hookAllConstructors(seat, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                final Object self = p.thisObject;
                // 触点光效：和模糊/圆角开关无关，装上就一直生效
                if (self instanceof android.view.View) installDockGlow((android.view.View) self);
                if (self instanceof android.view.View) watchRadiusSetting((android.view.View) self);
                if (!dockOn()) return;
                setBoolField(self, "mBackgroundVisible", true);
                try {
                    // 让 onDraw 一定会被调用（否则上面那个入口可能永远不触发）
                    ((android.view.View) self).setWillNotDraw(false);
                } catch (Throwable t) {
                    logOnce("willNotDraw", "dock: setWillNotDraw failed: " + t);
                }
                logOnce("seatCtor", "dock: OplusHotseat constructed");
                ((android.view.View) self).postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        dumpDockState(self);
                    }
                }, 3000);
            }
        });

        XposedBridge.log(TAG + "hooked dock blur (isSupportNewBlur=" + n1 + ", isFoldScreenExpanded=" + n2
                + ", setBlurParams=" + n3 + ", setDockerBackground=" + n4
                + ", updateBlurParams=" + n5 + ", onDraw=" + n6
                + ", getHotseatNormalBgDrawable=" + n7
                + ", updateDockerBgIfNecessary=" + n8
                + ", dockerGate=" + n10 + ", configChange=" + n11
                + ", prepDiag=" + n12 + ")");
    }

    /**
     * 监听圆角设置的变化，变了一次就重绘一次 Dock。
     *
     * <p>设置页改的是 {@code Settings.System}，桌面进程里的 {@code sRadiusDock} 是启动时读的缓存，
     * 不监听就只能重启桌面才生效 —— 用户看到的就是「滑块拖了没反应」。这里挂一个
     * ContentObserver，改完立刻把 Dock 标脏，下一帧走 {@link #dockDrawTick} 重读并重新下发圆角。
     */
    private static void watchRadiusSetting(final android.view.View seat) {
        if (sRadiusObserver) {
            sDockView = new java.lang.ref.WeakReference<>(seat);
            return;
        }
        final android.content.Context ctx = seat.getContext();
        if (ctx == null) return;
        try {
            android.database.ContentObserver o = new android.database.ContentObserver(
                    new android.os.Handler(android.os.Looper.getMainLooper())) {
                @Override
                public void onChange(boolean selfChange) {
                    sLastRadiusCfgAt = 0; // 立刻重读，不吃 800ms 节流
                    final android.view.View v = sDockView == null ? null : sDockView.get();
                    if (v == null) return;
                    // 只 invalidate 不保险：桌面在静态页面上不一定重走 onDraw，
                    // 所以这里直接把圆角下发一次（幂等，重复调用没有副作用）。
                    refreshDockRadiusCfg();
                    if (!sRadiusDockOn) {
                        XposedBridge.log(TAG + "dock: 圆角设置变化 -> 已关闭，保持原版");
                        return;
                    }
                    if (field(v, "mDockerBackgroundDrawable") != null) {
                        applyDockRadius(field(v, "mBlurProp"), v, false);
                    } else {
                        fallbackDockBackground(v);
                    }
                    v.invalidate();
                }
            };
            android.content.ContentResolver cr = ctx.getContentResolver();
            cr.registerContentObserver(
                    android.provider.Settings.System.getUriFor(Cfg.K_RADIUS_DOCK), false, o);
            cr.registerContentObserver(
                    android.provider.Settings.System.getUriFor(Cfg.K_RADIUS_DOCK_ON), false, o);
            sRadiusObserver = true;
            sDockView = new java.lang.ref.WeakReference<>(seat);
        } catch (Throwable t) {
            logOnce("radiusObserverFail", "dock: 圆角设置监听装不上: " + t);
        }
    }

    /**
     * 底栏圆角换算用的参考高度（px）。
     *
     * 圆角最终是画在**背景 drawable 自己的 bounds** 上的（模糊层用 mOriginBounds，
     * 纯色层用 setBounds 设的范围），所以百分比必须按这个高度换算，不能按 View 高度：
     * 17.5.5 的 OplusHotseat 是整块 CellLayout（手机上量出来能到整屏高度），
     * 按它算出来的 100% 会大得离谱，被 drawable 内部再夹一次，滑块就变成「拖了没反应」。
     */
    private static float dockBgHeightPx(Object seat) {
        try {
            Object d = field(seat, "mDockerBackgroundDrawable");
            if (d instanceof android.graphics.drawable.Drawable) {
                Object ob = field(d, "mOriginBounds");
                android.graphics.Rect b = ob instanceof android.graphics.Rect
                        ? (android.graphics.Rect) ob
                        : ((android.graphics.drawable.Drawable) d).getBounds();
                if (b != null && b.height() > 0) {
                    sDockBgHeightPx = b.height();
                    return sDockBgHeightPx;
                }
            }
            Object sw = field(seat, "mShortcutsAndWidgets");
            if (sw instanceof android.view.View && ((android.view.View) sw).getHeight() > 0) {
                sDockBgHeightPx = ((android.view.View) sw).getHeight();
                return sDockBgHeightPx;
            }
        } catch (Throwable ignored) {
        }
        return sDockBgHeightPx;
    }

    /**
     * 让底栏背景保持可见。
     *
     * 17.5.4 及以前是 `mBackgroundVisible` 这个 boolean；
     * 17.5.5 把这个字段删了，可见性改成 `OplusMultiValueAlpha` 上的属性，
     * 对外只剩 `setBackgroundVisible(boolean)` / `setBackgroundAlpha(float)`。
     * 所以这里两种都试，有字段就写字段，没有就走方法（调用本身会触发重绘，做 400ms 节流）。
     */
    private static void forceDockVisible(Object seat) {
        try {
            XposedHelpers.setBooleanField(seat, "mBackgroundVisible", true);
            return;
        } catch (Throwable ignored) {
        }
        final long now = android.os.SystemClock.uptimeMillis();
        if (now - sLastVisibleAt < 400) return;
        sLastVisibleAt = now;
        try {
            callLoose(seat, "setBackgroundVisible", true);
            Object alpha = callLoose(seat, "getBackgroundAlpha");
            Object a0 = alpha == null ? null : callLoose(alpha, "get", 0);
            Object v0 = a0 == null ? null : callLoose(a0, "getValue");
            if (!(v0 instanceof Number) || ((Number) v0).floatValue() < 0.99f) {
                callLoose(seat, "setBackgroundAlpha", 1f);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * ROM 算 Dock 底栏圆角用的比例常量。
     *
     * 17.5.4 及以前：`getHotseatNormalBgDrawable(ctx, height / 2f)`，即 0.5。
     * 17.5.5：改成 `height * BACKGROUND_SMOOTH_CORNER_RADIUS_FACTOR`，
     * 这个静态字段的值由 `SmoothRoundedManager.useSmoothCornerV2()` 决定（0.44 / 0.26）。
     *
     * 所以拿到参数后不能直接 `cap * 2` 当高度用，否则算出来的半径偏小，
     * 表现就是「滑块拖到 100% 也不是胶囊」。这里读真实常量反推高度。
     */
    private static float dockSmoothFactor() {
        if (sDockSmoothFactor > 0f) return sDockSmoothFactor;
        float f = 0.5f;
        try {
            Class<?> hs = XposedHelpers.findClassIfExists("com.android.launcher3.OplusHotseat", sLoader);
            if (hs != null) {
                float v = XposedHelpers.getStaticFloatField(hs, "BACKGROUND_SMOOTH_CORNER_RADIUS_FACTOR");
                if (v > 0.05f && v <= 0.6f) f = v;
            }
        } catch (Throwable ignored) {
        }
        sDockSmoothFactor = f;
        return f;
    }

    /**
     * 设置页改了圆角滑块后，桌面进程里的缓存还是旧的，必须重启桌面才生效 ——
     * 这里在 dock 绘制时节流重读一次设置，让滑块即时生效（也顺带处理「开关刚打开」的情况）。
     */
    private static void refreshDockRadiusCfg() {
        final android.content.Context ctx = sApp;
        if (ctx == null) return;
        final long now = android.os.SystemClock.uptimeMillis();
        if (now - sLastRadiusCfgAt < 800) return;
        sLastRadiusCfgAt = now;
        try {
            android.content.ContentResolver cr = ctx.getContentResolver();
            final boolean on = android.provider.Settings.System.getInt(cr, Cfg.K_RADIUS_DOCK_ON, 0) == 1;
            final int v = Cfg.clampRadius(android.provider.Settings.System.getInt(
                    cr, Cfg.K_RADIUS_DOCK, Cfg.DEF_RADIUS_DOCK));
            final boolean nextOn = sForcePhone && on;
            if (nextOn != sRadiusDockOn || v != sRadiusDock) {
                sRadiusDockOn = nextOn;
                sRadiusDock = v;
                sLastNodeShape = null; // 形状缓存失效，下一次绘制重新下发 outline
                XposedBridge.log(TAG + "dock: radius cfg -> " + (nextOn ? v + "%" : "off"));
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 把 Dock 栏（桌面首页底部图标栏）的背景裁成标准圆角（AOSP 圆弧）。
     *
     * 两个前提：
     * 1. 圆弧圆角半径几何上限就是「高度 / 2」（这台机器 Dock 高约 80dp → 40dp），再大就是胶囊、不再变化。
     *    所以超过一半的部分要靠**自己裁切**：角长可以超过高度一半，两端随半径增大逐渐收窄。
     * 2. 这台机器上底栏背景是 `RenderEffectDrawable`，里面是一个**带 backdrop RenderEffect 的 RenderNode**
     *    —— 它采样「自己背后」的内容来模糊。**绝对不能套 saveLayer**：图层里背后什么都没有，
     *    模糊会直接变空（1.14 就是这么把整个背景搞没的）。
     *    正确做法是给那个 RenderNode 设 outline，让它在合成时裁成我们的形状，不额外开图层。
     *
     * 拿不到 RenderNode（比如纯色背景）时退回老办法：直接把圆角交给桌面，并夹到「高度 / 2」。
     */
    private static void applyDockRadius(Object prop, Object seat, boolean fromBuild) {
        if (!ensureLoaded()) return;
        refreshDockRadiusCfg();
        if (!sRadiusDockOn) return;
        try {
            Object raw = field(seat, "mDockerBackgroundDrawable");
            if (!(raw instanceof android.graphics.drawable.Drawable)) return;
            final android.graphics.drawable.Drawable d = (android.graphics.drawable.Drawable) raw;
            final float dp = Cfg.clampRadius(sRadiusDock);
            final Object node = field(d, "mBlurNode");

            if (node instanceof android.graphics.RenderNode) {
                // 桌面自己的圆角归零，形状完全交给 outline
                if (fromBuild && prop != null) forceDockRadiusZero(prop, d);
                applyNodeOutline((android.graphics.RenderNode) node, d, dp);
                return;
            }

            // 没有 RenderNode：直接把圆角写给 drawable 自己，夹到高度一半
            Object rawTarget = field(seat, "mShortcutsAndWidgets");
            float h = rawTarget instanceof android.view.View ? ((android.view.View) rawTarget).getHeight() : 0f;
            if (h <= 0f) return;
            final int px = Math.round(Cfg.radiusPx(Cfg.clampRadius(sRadiusDock), h));

            // 同一个 drawable 且半径没变才跳过。注意必须比较实例：
            // 桌面会重建 LayerBlurDrawable，只比 px 的话新实例永远拿不到圆角（17.3.12 的坑）。
            final android.graphics.drawable.Drawable last =
                    sLastRadiusDrawable == null ? null : sLastRadiusDrawable.get();
            if (last == d && px == sLastFallbackRadiusPx) {
                // 同一个实例、同一个半径：还要确认桌面没把 mRadius 改回去（状态切换时会重置）
                Object cur = field(d, "mRadius");
                if (!(cur instanceof Number)
                        || Math.abs(((Number) cur).floatValue() - px) < 1f) {
                    return;
                }
            }

            // 17.3.12 起圆角的真正入口在 drawable 上：
            //   LayerBlurDrawable.setCornerRadius(float radius, boolean isFolder, ItemInfo)
            // 它内部会更新 mBlurDrawable（un.d）和 mDefaultDrawable 两层。
            // 老版本没有这个方法，退回 OplusBlurProperties.setBlurCornerRadius。
            boolean ok = callIfPresent(d, "setCornerRadius", (float) px, false, null);
            String via = "drawable.setCornerRadius";
            if (!ok) {
                ok = callIfPresent(prop, "setBlurCornerRadius", (float) px, false, null, true);
                via = "prop.setBlurCornerRadius";
            }
            if (ok) {
                sLastFallbackRadiusPx = px;
                sLastRadiusDrawable = new java.lang.ref.WeakReference<>(d);
            }
            logOnce("dockRadiusFallback", "dock: corner radius " + (int) dp + "dp -> " + px
                    + "px (no RenderNode, via=" + (ok ? via : "none") + ")");
        } catch (Throwable t) {
            logOnce("dockRadiusFail", "dock: dock radius failed: " + t);
        }
    }

    /**
     * 调用一个「返回 void」的方法，并报告是否真的调到了。
     *
     * <p>{@link #callLoose} 对 void 方法永远返回 null，分不清「调用成功」和「没找到方法」，
     * 而圆角这条路径恰恰需要知道到底有没有生效（17.3.12 上曾经静默失败过）。
     */
    private static boolean callIfPresent(Object target, String method, Object... args) {
        if (target == null) return false;
        for (Class<?> c = target.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(method) || m.getParameterCount() != args.length) continue;
                Object[] conv = coerce(m.getParameterTypes(), args);
                if (conv == null) continue;
                try {
                    m.setAccessible(true);
                    m.invoke(target, conv);
                    return true;
                } catch (Throwable ignored) {
                }
            }
        }
        return false;
    }

    /**
     * 把桌面自己那层圆角彻底压成 0。
     *
     * 只调 `setBlurCornerRadius(0f, …)` 不一定够：这个 drawable 是 `RenderEffectDrawable`，
     * 圆角既存在 `mRadius`（DirtyValue）里、也会同步到 `mDefaultDrawable`，
     * 真正画出来的又是 `com.oplus.posteffect` 那套参数。所以三处一起写，再手动触发一次参数刷新，
     * 最后把写完之后的值读回来打进日志 —— 一眼就能看出到底有没有生效。
     */
    private static void forceDockRadiusZero(Object prop, android.graphics.drawable.Drawable d) {
        try {
            callLoose(prop, "setBlurCornerRadius", 0f, false, null, true);
            Object rv = field(d, "mRadius");
            if (rv != null) callLoose(rv, "set", 0f);
            Object def = field(d, "mDefaultDrawable");
            if (def != null) callLoose(def, "setCornerRadius", 0f);

            // 关键：模糊层是 com.oplus.posteffect 的 shader 画的，形状由 CornerType 决定，
            // 半径只是「圆角有多大」。半径 0 仍然是「圆角为 0 的圆角矩形」，不是直角。
            // CornerType 的取值是 NONE / FULL / CONIC / G2，只有 NONE 才是真的直角。
            Object corner = field(d, "mCornerType");
            Object none = null;
            Class<?> ctCls = XposedHelpers.findClassIfExists("com.oplus.posteffect.params.CornerType", sLoader);
            if (ctCls != null) {
                try {
                    none = XposedHelpers.getStaticObjectField(ctCls, "a"); // CornerType.NONE
                } catch (Throwable ignored) { }
            }
            if (corner != null && none != null) callLoose(corner, "set", none);
            Object weight = field(d, "mCornerWeight");
            if (weight != null) callLoose(weight, "set", 0f);

            callLoose(d, "refreshEffectDrawableParam");
            logOnce("dockRadiusZero", "dock: radius->0 " + name(d)
                    + " mRadius=" + (rv == null ? null : field(rv, "value"))
                    + " cornerType=" + (corner == null ? null : field(corner, "value"))
                    + " type=" + intField(d, "type", -1));
        } catch (Throwable t) {
            logOnce("dockRadiusZeroFail", "dock: force radius 0 failed: " + t);
        }
    }

    /** 上次设到 RenderNode 上的形状参数，值没变就不重复设置。 */
    private static volatile String sLastNodeShape = "";
    /** 走「交给桌面圆角」兜底时上次设的 px，避免每帧重建路径。 */
    private static volatile int sLastFallbackRadiusPx = -1;

    /**
     * 上一次设过圆角的 drawable 实例（弱引用）。
     *
     * <p>桌面会重建 {@code LayerBlurDrawable}，新实例的圆角是默认值。
     * 只比较半径 px 的话，重建后就再也不会重设，表现为「圆角时好时坏 / 完全不生效」。
     */
    private static volatile java.lang.ref.WeakReference<android.graphics.drawable.Drawable>
            sLastRadiusDrawable;

    // ---------------- Dock 触点光效 ----------------

    private static final java.util.WeakHashMap<Object, DockGlow> sGlowMap = new java.util.WeakHashMap<>();
    private static volatile boolean sGlowHooked;
    /** `mDockerBackgroundDrawable` 的字段句柄：光斑要按**背景自己的 bounds** 裁剪，而不是 View 的。 */
    private static java.lang.reflect.Field sDockBgField;
    /** Dock 触点光效开关（默认开）。 */
    private static volatile boolean sDockGlowOn = true;
    /** 上次从 Settings 重读的时间，用来做节流（让开关切换后无需重启桌面）。 */
    private static volatile long sGlowCheckedAt;
    /**
     * 模块配置里唯一需要的 Context（只用来拿 ContentResolver）。
     *
     * 这里故意收成 Context 而不是 Application：桌面在建 DeviceProfile 的那一刻
     * （决定「有没有任务栏」）`ActivityThread.currentApplication()` 还是 null，
     * 但调用方手里已经有 Context 了，用参数里的 Context 才能读到配置，
     * 否则 forcePhone() 会在最关键的一次判断里返回 false，任务栏直接不创建。
     */
    private static android.content.Context sApp;

    /**
     * 给 Dock 装触点光效。
     *
     * 做法：把光斑画在 Hotseat 的 **foreground** 上（`View.setForeground` 会在子 View 之后绘制，
     * 所以光在图标之上），触点位置通过 hook `ViewGroup.dispatchTouchEvent` 拿到。
     * 只观察不拦截，Dock 自己的点击/长按/拖拽完全不受影响。
     */
    private static void installDockGlow(final android.view.View seat) {
        if (seat == null) return;
        try {
            synchronized (sGlowMap) {
                if (sGlowMap.containsKey(seat)) return;
                final float density = seat.getResources().getDisplayMetrics().density;
                if (sDockBgField == null) {
                    for (Class<?> c = seat.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                        try {
                            java.lang.reflect.Field f = c.getDeclaredField("mDockerBackgroundDrawable");
                            f.setAccessible(true);
                            sDockBgField = f;
                            break;
                        } catch (NoSuchFieldException ignored) {
                        }
                    }
                }
                final DockGlow glow = new DockGlow(seat, 96f * density);
                sGlowMap.put(seat, glow);
                seat.setForeground(glow);
            }
            if (!sGlowHooked) {
                sGlowHooked = true;
                final java.lang.reflect.Method m = android.view.ViewGroup.class
                        .getDeclaredMethod("dispatchTouchEvent", android.view.MotionEvent.class);
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        DockGlow g;
                        synchronized (sGlowMap) {
                            g = sGlowMap.get(p.thisObject);
                        }
                        if (g != null && p.args.length == 1
                                && p.args[0] instanceof android.view.MotionEvent) {
                            g.onTouch((android.view.MotionEvent) p.args[0]);
                        }
                    }
                });
            }
            logOnce("dockGlow", "dock: touch glow listener installed (总开关/光效开关关闭时不绘制)");
        } catch (Throwable t) {
            logOnce("dockGlowFail", "dock: touch glow failed: " + t);
        }
    }

    /** 光斑裁剪路径缓存（尺寸/圆角没变就不重建）。 */
    private static final android.graphics.Path sGlowClipPath = new android.graphics.Path();
    private static final android.graphics.RectF sGlowClipRect = new android.graphics.RectF();
    private static String sGlowClipKey = "";

    private static android.graphics.Path glowClip(android.graphics.Rect b, float r) {
        final String key = b.left + "," + b.top + "," + b.right + "," + b.bottom + "@" + (int) r;
        if (!key.equals(sGlowClipKey)) {
            sGlowClipRect.set(b.left, b.top, b.right, b.bottom);
            buildRoundRect(sGlowClipPath, sGlowClipRect, r);
            sGlowClipKey = key;
        }
        return sGlowClipPath;
    }

    /** 触点光斑：白色径向渐变，按下渐亮、松手渐隐，跟着手指走。 */
    private static final class DockGlow extends android.graphics.drawable.Drawable implements Runnable {
        private static final int PEAK_ALPHA = 72;   // 0..255，峰值不透明度约 28%
        private final android.view.View host;
        private final float radius;
        private final android.graphics.Paint paint =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private float cx = -1f, cy = -1f;
        private float level;        // 0..1，用于淡入淡出
        private boolean pressed;

        DockGlow(android.view.View host, float radius) {
            this.host = host;
            this.radius = radius;
            // 着色器固定在原点，绘制时 translate 到触点，避免每次移动都重建 shader
            paint.setShader(new android.graphics.RadialGradient(0f, 0f, radius,
                    new int[]{0xFFFFFFFF, 0x55FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.45f, 1f},
                    android.graphics.Shader.TileMode.CLAMP));
            paint.setAlpha(0);
        }

        void onTouch(android.view.MotionEvent e) {
            if (!dockGlowOn()) {
                // 开关关掉了：如果正在亮着就让它淡出
                if (pressed || level > 0f) {
                    pressed = false;
                    host.removeCallbacks(this);
                    host.post(this);
                }
                return;
            }
            final int a = e.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN
                    || a == android.view.MotionEvent.ACTION_MOVE) {
                cx = e.getX();
                cy = e.getY();
                pressed = true;
                host.removeCallbacks(this);
                host.post(this);
            } else if (a == android.view.MotionEvent.ACTION_UP
                    || a == android.view.MotionEvent.ACTION_CANCEL) {
                pressed = false;
                host.removeCallbacks(this);
                host.post(this);
            }
        }

        @Override
        public void run() {
            final float target = pressed ? 1f : 0f;
            level += (target - level) * 0.25f;          // 约 6~8 帧到位
            if (Math.abs(target - level) < 0.03f) level = target;
            paint.setAlpha((int) (PEAK_ALPHA * level));
            invalidateSelf();
            if (level != target) host.postDelayed(this, 16L);
        }

        @Override
        public void draw(android.graphics.Canvas canvas) {
            if (!sDockGlowOn || level <= 0.02f || cx < 0f) return;
            // 裁剪用**背景 drawable 自己的 bounds**：View 往往比胶囊大（有内边距），
            // 按 View 裁剪会让光斑在左右两端露出直角/多出一圈，看起来像“异常图层”。
            android.graphics.Rect b = null;
            try {
                if (sDockBgField != null) {
                    final Object d = sDockBgField.get(host);
                    if (d instanceof android.graphics.drawable.Drawable) {
                        final android.graphics.Rect bb = ((android.graphics.drawable.Drawable) d).getBounds();
                        if (bb != null && bb.width() > 0 && bb.height() > 0) b = bb;
                    }
                }
            } catch (Throwable ignored) {
            }
            final int vw = host.getWidth();
            final int vh = host.getHeight();
            if (vw <= 0 || vh <= 0) return;
            if (b == null) b = new android.graphics.Rect(0, 0, vw, vh);
            // 背景 drawable 的 bounds 可能挂在子 View 上（坐标系和 Hotseat 不同），
            // 直接拿来当裁剪区会左右错位。这里**按尺寸在 View 里居中**重建矩形，
            // 保证裁剪区永远左右对称、和胶囊同宽同高。
            final int bw = b.width();
            final int bh = b.height();
            final int left = (vw - bw) / 2;
            final int top = (vh - bh) / 2;
            b = new android.graphics.Rect(left, top, left + bw, top + bh);
            final float r = sRadiusDockOn
                    ? Cfg.radiusPx(Cfg.clampRadius(sRadiusDock), bh)
                    : bh / 2f;
            logOnce("dockGlowRect",
                    "dock glow clip: view=" + vw + "x" + vh + " bg=" + bw + "x" + bh
                            + " -> " + b.left + "," + b.top + "," + b.right + "," + b.bottom
                            + " r=" + (int) r);
            canvas.save();
            canvas.clipPath(glowClip(b, r));
            canvas.translate(cx, cy);
            canvas.drawCircle(0f, 0f, radius, paint);
            canvas.restore();
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** 给底栏背景的 RenderNode 设圆角 outline（不额外开图层，backdrop 模糊照常工作）。 */
    private static void applyNodeOutline(android.graphics.RenderNode node,
                                        android.graphics.drawable.Drawable d, float dp) {
        Object ob = field(d, "mOriginBounds");
        android.graphics.Rect b = ob instanceof android.graphics.Rect
                ? (android.graphics.Rect) ob : d.getBounds();
        final int w = b.width(), h = b.height();
        if (w <= 0 || h <= 0) return;
        final String key = ((int) dp) + ":" + w + "x" + h;
        if (key.equals(sLastNodeShape)) return;
        try {
            // 百分比 → 半径 px：100% 就是高度一半（两端半圆的胶囊）
            float px = Cfg.radiusPx(Cfg.clampRadius(sRadiusDock), h);
            android.graphics.Path path = new android.graphics.Path();
            buildRoundRect(path, new android.graphics.RectF(0, 0, w, h), px);
            android.graphics.Outline outline = new android.graphics.Outline();
            outline.setPath(path);
            node.setOutline(outline);
            node.setClipToOutline(true);
            sLastNodeShape = key;
            XposedBridge.log(TAG + "dock: render-node outline " + (int) dp + "% -> " + (int) px
                    + "px on " + w + "x" + h);
        } catch (Throwable t) {
            logOnce("dockRadiusNodeFail", "dock: render-node outline failed: " + t);
        }
    }

    /**
     * 生成圆角矩形路径 —— 轮廓按 AOSP 的胶囊/圆角来，只把「肩部」的曲率做成缓入。
     *
     * 纯圆弧（`Path.addRoundRect`）在直边切进圆弧的位置曲率从 0 突跳到 1/r，
     * 大圆角时那个切点很硬；这里每角改用一段三次贝塞尔：
     *
     * - 控制点都落在**直边的切线**上，所以曲线两端的曲率都是 0，和直边天然接上，没有突变；
     * - 角的长度**严格等于半径**（`a = min(R, w/2, h/2)`），绝不像上一版那样乘 1.2 去拉长 ——
     *   拉长会让水平方向比垂直方向铺得更开，100% 时两端就被拉成蛋形、显得尖。
     * - 控制距离取 `0.6a`（圆弧是 `0.5523a`）：比圆弧稍微鼓一点，中间曲率略高、
     *   两端曲率为 0，整体轮廓仍是标准胶囊，但过渡是缓的。
     *
     * R = 高度一半时 a = h/2，两端自然收成半圆胶囊，和系统原生观感一致。
     */
    private static void buildRoundRect(android.graphics.Path path, android.graphics.RectF r, float radiusPx) {
        path.reset();
        final float w = r.width(), h = r.height();
        if (w <= 0 || h <= 0) return;
        if (radiusPx < 1f) {
            path.addRect(r, android.graphics.Path.Direction.CW);
            return;
        }
        // 三个上限一起夹：半径、半宽、半高，保证角在任何尺寸下都不会被拉伸
        final float a = Math.min(radiusPx, Math.min(w, h) / 2f);
        final float d = a * 0.6f;
        final float l = r.left, t = r.top, rr = r.right, b = r.bottom;

        path.moveTo(l + a, t);
        path.lineTo(rr - a, t);
        path.cubicTo(rr - a + d, t, rr, t + a - d, rr, t + a);   // 右上
        path.lineTo(rr, b - a);
        path.cubicTo(rr, b - a + d, rr - a + d, b, rr - a, b);   // 右下
        path.lineTo(l + a, b);
        path.cubicTo(l + a - d, b, l, b - a + d, l, b - a);      // 左下
        path.lineTo(l, t + a);
        path.cubicTo(l, t + a - d, l + a - d, t, l + a, t);      // 左上
        path.close();
    }


    /**
     * 按「方法名 + 参数个数」找实例方法再调用（含父类），避免重载 / 空参数导致的 NoSuchMethodError。
     */
    private static Object callLoose(Object target, String method, Object... args) {
        if (target == null) return null;
        for (Class<?> c = target.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(method) || m.getParameterCount() != args.length) continue;
                Object[] conv = coerce(m.getParameterTypes(), args);
                if (conv == null) continue;
                try {
                    m.setAccessible(true);
                    return m.invoke(target, conv);
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    /**
     * 按方法的声明参数类型把实参转好再反射调用。
     *
     * 这一步很关键：`setBlurCornerRadius(float, boolean, ItemInfo, boolean)` 的第一个参数是 **float**，
     * 如果直接传 Integer，`Method.invoke` 会抛 IllegalArgumentException，
     * 而我们又用 catch 吞掉了异常 —— 结果就是「调了但没生效」，排查起来极其隐蔽（1.20 及以前就是这样）。
     */
    private static Object[] coerce(Class<?>[] types, Object[] args) {
        Object[] out = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            Class<?> t = types[i];
            Object a = args[i];
            if (a == null) {
                if (t.isPrimitive()) return null;
                out[i] = null;
            } else if (t.isInstance(a)) {
                out[i] = a;
            } else if (t == float.class && a instanceof Number) {
                out[i] = ((Number) a).floatValue();
            } else if (t == double.class && a instanceof Number) {
                out[i] = ((Number) a).doubleValue();
            } else if (t == int.class && a instanceof Number) {
                out[i] = ((Number) a).intValue();
            } else if (t == long.class && a instanceof Number) {
                out[i] = ((Number) a).longValue();
            } else if (t == boolean.class && a instanceof Boolean) {
                out[i] = a;
            } else {
                return null;
            }
        }
        return out;
    }

    /**
     * 每次绘制前跑一遍：保证底栏背景「存在且可见」。
     * 有 drawable 就只补 alpha；没有就（节流后）替桌面调一次 updateDockerBgIfNecessary，
     * 还建不出来才走兜底。
     */
    private static void dockDrawTick(Object self) {
        try {
            setBoolField(self, "mBackgroundVisible", true);
            refreshDockRadiusCfg();
            Object bgNow = field(self, "mDockerBackgroundDrawable");
            if (bgNow != null) {
                // 模糊开着却只有纯色层（或者刚切了深浅色）：让 ROM 按当前主题重建一次模糊背景。
                if (self instanceof android.view.View
                        && (sThemeDirty || (blurOn() && !isBlurDrawable(bgNow)))
                        && allowUpgrade((android.view.View) self)) {
                    rebuildDockBlur((android.view.View) self);
                    bgNow = field(self, "mDockerBackgroundDrawable");
                }
                if (bgNow != null) {
                    forceDockAlpha(self);
                    // 背景已经建好了：这里补一次圆角（构造时高度可能还是 0，那一次会跳过）
                    applyDockRadius(field(self, "mBlurProp"), self, false);
                    return;
                }
            }
            // 桌面还没建出背景。setDockerBackground 里会 new Canvas / Paint / RectF，
            // 不能每帧都试，这里按 200ms 一次、最多 30 次（约 6 秒）节流。
            long now = android.os.SystemClock.uptimeMillis();
            if (sBuildAttempts >= 30 || now - sLastBuildAt < 200) {
                fallbackDockBackground(self);
                return;
            }
            sLastBuildAt = now;
            sBuildAttempts++;
            final Boolean prev = enterDock(true);
            try {
                XposedHelpers.callMethod(self, "updateDockerBgIfNecessary");
                logOnce("callU", "dock: updateDockerBgIfNecessary called (from draw)");
            } finally {
                exitDock(prev);
            }
            if (field(self, "mDockerBackgroundDrawable") == null) {
                fallbackDockBackground(self);
            } else {
                sThemeDirty = false;   // 这次是用当前主题建的
                forceDockAlpha(self);
            }
        } catch (Throwable t) {
            logOnce("onDrawFail", "dock: draw tick failed: " + t);
        }
    }

    /**
     * 纯色兜底 -> 模糊层 的重建是否还可以再试。
     *
     * <p>只对同一个 Dock 视图计数；换主题时 {@code sThemeDirty} 会把计数清零。
     * 每次间隔 800ms 起步，最多 6 次（足够覆盖「View 还没 attach / 尺寸还是 0」的启动早期）。
     */
    private static boolean allowUpgrade(android.view.View seat) {
        long now = android.os.SystemClock.uptimeMillis();
        java.lang.ref.WeakReference<android.view.View> ref = sUpgradeSeat;
        if (ref == null || ref.get() != seat) {
            sUpgradeSeat = new java.lang.ref.WeakReference<>(seat);
            sUpgradeTries = 0;
            sUpgradeAt = 0;
        }
        if (sUpgradeTries >= 6) return false;
        if (now - sUpgradeAt < 800) return false;
        sUpgradeAt = now;
        sUpgradeTries++;
        return true;
    }

    /**
     * 在「底栏流程内」再调一次 ROM 的 {@code setDockerBackground()}。
     *
     * <p>17.6.3 的模糊分支要多过一道 {@code sp9.d()}（手机上恒 false），
     * 这里两个闸门都被 hook 放行，于是 ROM 会自己建 mBlurProp、按当前主题取 blend 颜色、
     * 并把 mDockerBackgroundDrawable 换成 BlurTransitionDrawable / RenderEffectDrawable。
     * 深色主题和亮色走的是同一段代码，只是 blend 颜色不同 —— 模糊不会再丢。
     */
    private static void rebuildDockBlur(android.view.View seat) {
        sThemeDirty = false;
        final Boolean prev = enterDock(true);
        try {
            XposedHelpers.callMethod(seat, "setDockerBackground");
            Object bg = field(seat, "mDockerBackgroundDrawable");
            XposedBridge.log(TAG + "dock: 重建背景 -> " + name(bg)
                    + (isBlurDrawable(bg) ? "（模糊层）" : "（仍是纯色，稍后再试）")
                    + " blurProp=" + name(field(seat, "mBlurProp")));
        } catch (Throwable t) {
            logOnce("rebuildBgFail", "dock: 重建背景失败: " + t);
        } finally {
            exitDock(prev);
        }
        seat.invalidate();
    }

    /** 一条日志说明底栏背景现在的状态：有没有 drawable、alpha 多少、有几个图标、模糊控制器是什么。 */
    private static void dumpDockState(Object seat) {
        if (!ensureLoaded()) return;
        try {
            Object d = field(seat, "mDockerBackgroundDrawable");
            int alpha = d instanceof android.graphics.drawable.Drawable
                    ? ((android.graphics.drawable.Drawable) d).getAlpha() : -1;
            Object raw = field(seat, "mShortcutsAndWidgets");
            android.view.ViewGroup target = raw instanceof android.view.ViewGroup
                    ? (android.view.ViewGroup) raw : null;
            XposedBridge.log(TAG + "dock summary: drawable=" + name(d) + " alpha=" + alpha
                    + " visible=" + boolField(seat, "mBackgroundVisible")
                    + " children=" + (target == null ? -1 : target.getChildCount())
                    + " size=" + (target == null ? "-" : target.getWidth() + "x" + target.getHeight())
                    + " blurProp=" + name(field(seat, "mBlurProp"))
                    + " attempts=" + sBuildAttempts
                    + " fallbacks=" + sFallbackCount);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "dock summary failed: " + t);
        }
    }

    /** 把底栏背景的 alpha 拉满（原版手机上是 0，所以有 drawable 也看不见）。 */
    private static void forceDockAlpha(Object seat) {
        Object d = field(seat, "mDockerBackgroundDrawable");
        if (!(d instanceof android.graphics.drawable.Drawable)) return;
        try {
            android.graphics.drawable.Drawable dd = (android.graphics.drawable.Drawable) d;
            int a = dd.getAlpha();
            if (a == 255) return;
            dd.setAlpha(255);
            ((android.view.View) seat).invalidate();
            logOnce("alpha", "dock: alpha forced 255 (was " + a + ")");
        } catch (Throwable t) {
            logOnce("alphaFail", "dock: force alpha failed: " + t);
        }
    }

    /**
     * 兜底背景还在用：只改它的圆角，不要每 400ms 重建一个新 drawable。
     *
     * <p>17.5.5 的 Pad 上模糊控制器建不出来（prepareBlur 返回 null），Dock 背景实际是
     * 这里兜底设上去的 {@code getHotseatNormalBgDrawable}。那条路径上
     * {@code mDockerBackgroundDrawable} 一直是 null，{@link #applyDockRadius} 根本走不进来，
     * 所以滑块的实时生效必须在这里做，否则就是「拖了没反应，重启桌面才变」。
     *
     * @return true 表示已经接管（调用方不要再往下建背景）
     */
    private static boolean retuneFallbackRadius(android.view.View target, long now) {
        final android.graphics.drawable.Drawable known =
                sFallbackDrawable == null ? null : sFallbackDrawable.get();
        if (known == null || target.getBackground() != known) return false;
        if (!sRadiusDockOn) return true;
        if (now - sLastRetuneAt < 120) return true;
        sLastRetuneAt = now;
        final float h = target.getHeight();
        if (h <= 0f) return true;
        final float px = Math.min(Cfg.radiusPx(Cfg.clampRadius(sRadiusDock), h), h / 2f);
        if (Math.abs(px - sFallbackRadiusPx) < 1f) return true;
        if (callIfPresent(known, "setCornerRadius", px)) {
            sFallbackRadiusPx = px;
            target.invalidate();
            // 只在真的变了才打日志，滑块拖动时正好能一条条看到
            XposedBridge.log(TAG + "dock: fallback radius -> " + Math.round(px) + "px ("
                    + Cfg.clampRadius(sRadiusDock) + "%, h=" + Math.round(h) + ")");
        }
        return true;
    }

    /**
     * 桌面自己没建出 drawable 时的兜底（只在 mDockerBackgroundDrawable 为空时调用，有节流）。
     * 注意：兜底只设 View 的背景，不写 mDockerBackgroundDrawable —— 否则桌面会认为背景已存在，
     * 以后即使条件具备也不会再自己建模糊背景了。
     */
    private static void fallbackDockBackground(Object seat) {
        final ClassLoader cl = sLoader;
        if (cl == null) return;
        Object raw = field(seat, "mShortcutsAndWidgets");
        android.view.ViewGroup target = raw instanceof android.view.ViewGroup
                ? (android.view.ViewGroup) raw : null;
        if (target == null) {
            logOnce("noTarget", "dock: mShortcutsAndWidgets is null");
            return;
        }
        if (target.getChildCount() == 0 || target.getWidth() <= 0 || target.getHeight() <= 0) return;
        long now = android.os.SystemClock.uptimeMillis();
        // 背景已经是兜底建的那个：只同步圆角，别重建
        if (retuneFallbackRadius(target, now)) return;
        // 只按时间节流，不再设总次数上限：17.5.5 上 ROM 有时会在重建视图后把背景清掉，
        // 次数用完就再也不补，表现就是「用着用着 Dock 背景没了」。
        if (now - sLastFallbackAt < 400) return;
        sLastFallbackAt = now;
        sFallbackCount++;
        android.content.Context ctx = target.getContext();

        // 1) 走桌面自己的模糊工厂。17.6.3 起 ROM 用 RenderEffect（UniRender）和老的 LayerBlur
        //    两套实现，BlurBaseFactory 会按 sys.unirender 分派；直接调 OplusBlurProperties.prepareBlur
        //    在这些机器上恒 null（日志里的 `prepareBlur returned null` 就是它），深色下就只剩纯色层。
        try {
            Object props = null;
            Class<?> factory = findOptional(cl, "dock blur factory",
                    "com.android.launcher3.uioverrides.states.blurdrawable.BlurBaseFactory");
            if (factory != null) {
                props = callStaticLoose(factory, "prepareBlurBase",
                        target, ctx, false, false, 4, true);
            }
            if (props == null) {
                Class<?> companion = XposedHelpers.findClass(
                        "com.android.launcher3.uioverrides.states.blurdrawable.OplusBlurProperties$Companion", cl);
                props = callStaticLoose(companion, "prepareBlur", target, ctx, false, false, 4, false);
            }
            if (props != null) {
                android.graphics.drawable.Drawable bg = target.getBackground();
                if (bg != null) bg.setAlpha(255);
                logOnce("ownBlur", "dock: own blur attached, prop=" + name(props)
                        + " bg=" + name(bg));
                return;
            }
            logOnce("ownBlurNull", "dock: prepareBlurBase / prepareBlur 都返回 null");
        } catch (Throwable t) {
            logOnce("ownBlurErr", "dock: prepareBlur failed: " + t);
        }

        // 2) 桌面自己的纯色 docker 背景（折叠屏展开时用的就是它）
        try {
            Class<?> eu = XposedHelpers.findClass("com.android.launcher3.hotseat.expand.ExpandUtils", cl);
            // 传参要跟 ROM 保持一致（17.5.5 是高度 × 常量），这样上面那个 hook 反推出的高度才准
            Object d = callStaticLoose(eu, "getHotseatNormalBgDrawable",
                    ctx, target.getHeight() * dockSmoothFactor());
            if (d instanceof android.graphics.drawable.Drawable) {
                android.graphics.drawable.Drawable dd = (android.graphics.drawable.Drawable) d;
                dd.setAlpha(255);
                target.setBackground(dd);
                sFallbackDrawable = new java.lang.ref.WeakReference<>(dd);
                sFallbackRadiusPx = -1f; // 下一次 tick 用当前滑块值校准一次
                logOnce("solid", "dock: fallback to getHotseatNormalBgDrawable " + name(dd));
                return;
            }
            logOnce("solidNull", "dock: getHotseatNormalBgDrawable returned null");
        } catch (Throwable t) {
            logOnce("solidErr", "dock: getHotseatNormalBgDrawable failed: " + t);
        }

        // 3) 最后兜底：半透明胶囊，保证一定有可见背景（圆弧半径夹到高度一半）
        try {
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            g.setColor(0x40FFFFFF);
            float hh = target.getHeight();
            float want = sRadiusDockOn
                    ? Cfg.radiusPx(Cfg.clampRadius(sRadiusDock), hh)
                    : 28f * ctx.getResources().getDisplayMetrics().density;
            g.setCornerRadius(Math.min(want, hh / 2f));
            target.setBackground(g);
            sFallbackDrawable = new java.lang.ref.WeakReference<>(g);
            sFallbackRadiusPx = Math.min(want, hh / 2f);
            logOnce("plain", "dock: fallback to plain translucent capsule");
        } catch (Throwable t) {
            logOnce("plainErr", "dock: plain capsule failed: " + t);
        }
    }

    // ==================== 隐藏手势指示条 ====================

    private static boolean hideHandle() {
        return ensureLoaded() && sHideHandle;
    }

    /**
     * 隐藏手势指示条。全面屏手势下，任务栏在应用里画的那条底部小横条是 StashedHandleView，
     * 它的颜色全部经过 updateHandleColor(ZZZ) 设置（背景色 = 横条本身）。
     * 开启后把背景色固定为透明：看不见，但视图仍在，手势、动画、窗口高度等逻辑完全不受影响。
     */
    private void hookHideHandle(ClassLoader cl) {
        Class<?> hv = XposedHelpers.findClass("com.android.launcher3.taskbar.StashedHandleView", cl);
        XposedBridge.hookAllMethods(hv, "updateHandleColor", new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam p) throws Throwable {
                if (!hideHandle()) {
                    return XposedBridge.invokeOriginalMethod(p.method, p.thisObject, p.args);
                }
                ((android.view.View) p.thisObject).setBackgroundColor(android.graphics.Color.TRANSPARENT);
                return null;
            }
        });
        XposedBridge.hookAllConstructors(hv, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                if (hideHandle()) {
                    ((android.view.View) p.thisObject).setBackgroundColor(android.graphics.Color.TRANSPARENT);
                }
            }
        });
        XposedBridge.log(TAG + "hooked stashed handle (gesture bar)");
    }

    // ==================== 桌面图标刷新 ====================

    /** 读「桌面图标刷新令牌」；拿不到 Context 时返回 -1。 */
    private static int iconRefreshToken() {
        try {
            if (sApp == null) {
                final Class<?> at = Class.forName("android.app.ActivityThread");
                sApp = (android.content.Context) at.getMethod("currentApplication").invoke(null);
            }
            if (sApp == null) return -1;
            return android.provider.Settings.System.getInt(
                    sApp.getContentResolver(), Cfg.K_ICON_REFRESH, 0);
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * 隐藏 / 恢复桌面图标后，让桌面自己重载一遍。
     *
     * 为什么需要：`setComponentEnabledSetting` 改了 alias 的启用状态后，系统会发 PACKAGE_CHANGED，
     * 但 ColorOS 桌面并不跟着刷新（实测图标不出现也不消失），必须自己推。
     *
     * 做法：设置页只把 [Cfg.K_ICON_REFRESH] 这个令牌 +1，桌面进程在 `Launcher.onResume` 里比对，
     * 变了就调 `LauncherModel.forceReload()` —— 全程在桌面进程内完成，
     * **不用 root、也不用杀掉桌面进程**（比 `am force-stop` 温和得多）。
     *
     * 时机：用户从设置页回到桌面那一刻重载，正好是能看见图标的时候。
     */
    private void hookIconRefresh(ClassLoader cl) {
        Class<?> launcher = XposedHelpers.findClass("com.android.launcher3.Launcher", cl);
        XposedBridge.hookAllMethods(launcher, "onResume", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                try {
                    final int token = iconRefreshToken();
                    if (token < 0) return;
                    // 第一次只记录：进程刚起来时本来就加载的是最新状态，不必重载
                    if (sIconRefreshSeen < 0) {
                        sIconRefreshSeen = token;
                        return;
                    }
                    if (token == sIconRefreshSeen) return;
                    sIconRefreshSeen = token;

                    Object model = XposedHelpers.callMethod(p.thisObject, "getModel");
                    if (model == null) return;
                    XposedHelpers.callMethod(model, "forceReload");
                    XposedBridge.log(TAG + "launcher icons refreshed (token=" + token + ")");
                } catch (Throwable t) {
                    XposedBridge.log(TAG + "icon refresh failed: " + t);
                }
            }
        });
        XposedBridge.log(TAG + "hooked launcher icon refresh");
    }

    /**
     * 「手机强制开启任务栏」是否生效 —— forcePhone() 才是那条判断，见 forcePhone()。
     *
     * 3.01 起不再看「启用自定义尺寸」：那个开关只管三个尺寸。
     * 反过来，只要「手机强制开启任务栏」关着，forcePhone() 就是 false，
     * isSmallScreenForTaskbar / isTaskbarPresent / TaskbarProfile 全部原样放行，
     * 不会再出现「模块关了还在动桌面」。
     */
    private static boolean isPhoneDevice() {
        try {
            Context c = sApp;
            if (c == null) {
                c = (Context) XposedHelpers.callStaticMethod(
                        XposedHelpers.findClass("android.app.ActivityThread", null),
                        "currentApplication");
            }
            if (c == null) return false;
            return c.getResources().getConfiguration().smallestScreenWidthDp < 600;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 真正生效的「任务栏显示方式」—— 只决定 ROM 建哪套布局。
     *
     * 2.95 起模块不再自己发明样式：系统桌面「设置 → 任务栏 → 任务栏显示方式」
     * 选的是常驻还是悬浮，ROM 就建哪套布局，模块一个像素都不改。
     * 手机上唯一要做的是让这两套布局都能在 displayId 0 上建出来。
     */
    private static int effectiveTransient() {
        return transientMode();
    }

    private static boolean forcePhone() {
        // 3.01：不再要求「启用自定义尺寸」。那个开关只管三个尺寸，用户只想要任务栏
        // 时会把它关着（日志里就是 enabled=false + forcePhone=true），以前整个模块都跟着停手。
        return ensureLoaded() && sForcePhone && romTaskbarOn();
    }

    /**
     * 系统任务栏设置页里的第一项「应用内显示任务栏」。
     *
     * 这一项就是 `Settings.System.enable_launcher_taskbar`（默认 1）。用户把它关掉
     * 等于「我不要任务栏」，模块必须一起停手 —— 否则我们那几条「强制创建」的 hook
     * 会把 ROM 刚拆掉的任务栏又建回来，表现就是：开关关了，底部上滑照样能叫出一条。
     *
     * 每次现读而不是跟着配置缓存：这个开关随时可能被改，开关一翻就得立刻生效。
     */
    private static boolean romTaskbarOn() {
        try {
            final android.content.Context c = sApp;
            if (c == null) return true;
            return android.provider.Settings.System.getInt(
                    c.getContentResolver(), Cfg.K_LAUNCHER_TASKBAR, 1) == 1;
        } catch (Throwable t) {
            return true;   // 读不到就按 ROM 默认值（开）处理，别把功能误关
        }
    }

    /**
     * 手机强制开启任务栏。原版在手机上有三道拦截：
     * 1. AppFeatureUtils.isTaskbarSupport / FeatureOption.getSIsSupportTaskBar：机型是否支持任务栏（决定是否创建 TaskbarManager）。
     * 2. TaskbarProfile$Companion.isSmallScreenForTaskbar：小屏（手机）不显示任务栏。
     * 3. DeviceProfileExtOplusImpl.isTaskbarPresent：手机的 DeviceProfile 扩展恒返回 false，
     *    这里改成与平板实现一致：「任务栏总开关已开 且 未处于省电模式」。
     */
    private void hookPhoneForce(ClassLoader cl) {
        XC_MethodReplacement forceTrue = new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam p) throws Throwable {
                if (forcePhone()) return Boolean.TRUE;
                return XposedBridge.invokeOriginalMethod(p.method, p.thisObject, p.args);
            }
        };
        XC_MethodReplacement forceFalse = new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam p) throws Throwable {
                if (forcePhone()) return Boolean.FALSE;
                return XposedBridge.invokeOriginalMethod(p.method, p.thisObject, p.args);
            }
        };
        // 17.5.4 起这两个类整包被裁掉/混淆，找不到就跳过；
        // 真正的主闸门是下面的 TaskbarProfile.isSmallScreenForTaskbar 和
        // DeviceProfileExtOplusImpl.isTaskbarPresent，那两个还在。
        Class<?> appFeature = findOptional(cl, "机型是否支持任务栏",
                "com.android.common.util.AppFeatureUtils");
        if (appFeature != null) {
            XposedBridge.hookAllMethods(appFeature, "isTaskbarSupport", forceTrue);
        }
        Class<?> featureOption = findOptional(cl, "任务栏机型开关",
                "com.android.common.config.FeatureOption");
        if (featureOption != null) {
            XposedBridge.hookAllMethods(featureOption, "getSIsSupportTaskBar", forceTrue);
        }
        XposedBridge.hookAllMethods(XposedHelpers.findClass(
                "com.android.launcher3.taskbar.TaskbarProfile$Companion", cl),
                "isSmallScreenForTaskbar", forceFalse);

        final Class<?> cfgCompanion = XposedHelpers.findClass(
                "com.android.launcher3.taskbar.TaskbarSettingsConfig$Companion", cl);
        final Class<?> powerSave = XposedHelpers.findClassIfExists(
                "com.android.launcher.powersave.a", cl);
        XposedBridge.hookAllMethods(XposedHelpers.findClass(
                "com.android.launcher3.DeviceProfileExtOplusImpl", cl), "isTaskbarPresent",
                new XC_MethodReplacement() {
                    @Override
                    protected Object replaceHookedMethod(MethodHookParam p) throws Throwable {
                        // 参数就是 Context，用它加载配置：这次判断发生在 Application 之前，
                        // 原来的 ensureLoaded() 在这里永远拿不到 Application，forcePhone() 恒 false，
                        // 于是原样放行 ROM 的 false —— 任务栏根本不会创建（这就是「模块不生效」）。
                        final Context ctx = (Context) p.args[0];
                        if (!ensureLoaded(ctx)) {
                            logOnce("present_not_ready", "isTaskbarPresent: 配置未就绪，本次按 ROM 原值");
                            return XposedBridge.invokeOriginalMethod(p.method, p.thisObject, p.args);
                        }
                        if (!forcePhone()) {
                            return XposedBridge.invokeOriginalMethod(p.method, p.thisObject, p.args);
                        }
                        // 替换逻辑抛异常会直接传进桌面进程，这里必须自己兜底
                        try {
                            Object cfg = XposedHelpers.callStaticMethod(cfgCompanion, "get", ctx);
                            boolean on = (Boolean) XposedHelpers.callMethod(cfg, "isTaskbarSettingEnable");
                            boolean saving = false;
                            try {
                                if (powerSave != null) {
                                    Object ps = XposedHelpers.callStaticMethod(powerSave, "g", ctx);
                                    saving = XposedHelpers.getBooleanField(ps, "d");
                                }
                            } catch (Throwable ignored) { }
                            final boolean r = on && !saving;
                            logOnce("present_" + r + "_" + on + "_" + saving,
                                    "isTaskbarPresent: enable=" + on + " powerSave=" + saving + " -> " + r);
                            return r;
                        } catch (Throwable t) {
                            XposedBridge.log(TAG + "isTaskbarPresent fallback: " + t);
                            return XposedBridge.invokeOriginalMethod(p.method, p.thisObject, p.args);
                        }
                    }
                });
        // 双保险：TaskbarProfile 自己还会再算一遍「有没有任务栏」
        // （mDisplayId 不是 0/-1 时受 isSmallScreenForTaskbar、isTaskbarSettingEnable、
        //  省电等一堆条件影响），这里在构造完成后直接把结果置 true。
        try {
            final Class<?> profile = findOptional(cl, "任务栏配置",
                    "com.android.launcher3.taskbar.TaskbarProfile");
            if (profile != null) {
                XposedBridge.hookAllConstructors(profile, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        if (!forcePhone()) return;
                        try {
                            if (!XposedHelpers.getBooleanField(p.thisObject, "mIsTaskbarPresent")) {
                                XposedHelpers.setBooleanField(p.thisObject, "mIsTaskbarPresent", true);
                                logOnce("profile_present", "TaskbarProfile.mIsTaskbarPresent false -> true（模块强制）");
                            }
                        } catch (Throwable t) {
                            logOnce("profile_present_err", "TaskbarProfile 强制失败: " + t);
                        }
                    }
                });
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "强制任务栏存在失败: " + t);
        }
        // 关于「手机强制开任务栏」：桌面 17.5.4 起 ROM 把任务栏收窄成了**副屏专用**，
        // 主屏这条路被三道闸门串起来掐死（详见 hookPhoneForceCreate）。
        // 下面这些 hook 保留着：Pad 上依然有效；手机上的「补建」放在下一个步骤里。
        XposedBridge.log(TAG + "hooked phone force-enable");
    }

    /** 收集一个类（含父类）的全部字段，按类型找 ROM 的字段比按名字稳。 */
    private static java.util.List<java.lang.reflect.Field> allFields(Class<?> c) {
        java.util.ArrayList<java.lang.reflect.Field> out = new java.util.ArrayList<>();
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            for (java.lang.reflect.Field f : k.getDeclaredFields()) out.add(f);
        }
        return out;
    }

    /**
     * 手机主屏强行建任务栏（实验性，只跟「手机强制开启任务栏」开关走）。
     *
     * 反编译 17.5.5 后确认：主屏任务栏的总闸是混淆类里的 `static boolean K0`
     * （17.5.4 = rp3，17.5.5 = gp3），值由 `uy.R1() && d01.G()` 在 <clinit> 里算一次，
     * 手机机型恒为 false。它同时掐着两处：
     *
     *   ① TaskbarManager 的构造末尾 `if (!K0) return;`
     *      → 监听器、ImeStateManage.initState()、isTaskbarSettingEnable 全都不装。
     *   ② OplusTaskbarManager.recreateTaskbar 第一句
     *      `if (!K0) { recreateSecondaryTaskbars(reason, animate); return; }`
     *      → 永远只建副屏，`mTaskbarActivityContext` 一直是 null，主屏什么都不建。
     *
     * 注意方向：**K0 == true 才是主屏正路**。之前把它按成 false（以为 false 才走主屏）是反的，
     * 结果被死死钉在 recreateSecondaryTaskbars 上，怎么补建都看不到任务栏。
     *
     * K0 非 final，且每个读点都是 sget-boolean 现读，所以反射改一次就长期有效。
     * 打开后 recreateTaskbar 会走 0x00ec 那段主屏逻辑，用
     * `new TaskbarActivityContext(mContext, dp, profile, navBtn, true, primaryDisplayId)` 建栏。
     *
     * 三道闸门里任何一道抛异常都只打日志，桌面继续按原样跑。
     */
    private void hookPhoneForceCreate(ClassLoader cl) {
        final Class<?> mgr = findOptional(cl, "任务栏管理器",
                "com.android.launcher3.taskbar.TaskbarManager");
        if (mgr == null) return;

        // ③-1：主屏也「需要建任务栏」
        hookFirstMethod(mgr, new String[]{"shouldCreateTaskbarForDisplay"}, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                if (!forcePhone()) return;
                try {
                    Object d = p.args.length > 0 ? p.args[0] : null;
                    if (d == null) return;
                    if ((Integer) XposedHelpers.callMethod(d, "getDisplayId") == 0) {
                        p.setResult(Boolean.TRUE);
                        logOnce("force_should", "force: shouldCreateTaskbarForDisplay(0) -> true");
                    }
                } catch (Throwable ignored) { }
            }
        });

        // initializeTaskbarForDisplay 是**副屏**专用路径（开头 `if (displayId == 0) return`，
        // 建完只塞进 mTaskbarContexts / mDisplayContexts，永远不碰 mTaskbarActivityContext）。
        // 曾经在这里把 Display.getDisplayId() 骗一次好让它过 guard，结果整个方法都用那个假 id，
        // 上下文被存成 mTaskbarContexts{1=...}、mTaskbarActivityContext 仍然是 null。别再碰它。

        // ③ 时机：桌面 Activity 挂上来的那一刻建栏。
        // recreateTaskbar 里是 `if (mActivity != null) setUIController(createTaskbarUIControllerForActivity(mActivity));`，
        // 在 Activity 之前建的话 UIController 一直是 DEFAULT，窗口建出来了却什么都不画
        // （实测：dumpsys 里 Taskbar 窗口 shown=true，但屏幕上全透明）。
        // setActivity 是唯一把 StatefulActivity 交给任务栏的地方，挂它最准。
        hookFirstMethod(mgr, new String[]{"setActivity"}, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                if (!forcePhone()) return;
                try {
                    Object m = p.thisObject;
                    if (fieldOf(m, "mTaskbarActivityContext") == null) {
                        forceRecreate(m, "module_force_activity");
                    } else {
                        attachUiController(m);
                        fixTaskbarWindow(fieldOf(m, "mTaskbarActivityContext"));
                    }
                } catch (Throwable t) {
                    XposedBridge.log(TAG + "force: setActivity 后建栏失败: " + t);
                }
            }
        });

        // ⑤ Home 判定：桌面上有悬浮 Dock（OplusHotseat），ROM 会把任务栏图标淡出。
        // 我们自绘的底色如果照画，就是一条白条压在 Dock 上。所以要知道「现在是不是在桌面」。
        // 反射查 mActivity.hasBeenResumed() 不可靠（TaskbarActivityContext 上没有 mActivity 字段），
        // 直接挂 Launcher 的 onResume/onPause —— 任务栏本来就跑在桌面进程里。
        try {
            Class<?> launcherCls = XposedHelpers.findClassIfExists(
                    "com.android.launcher3.Launcher", cl);
            if (launcherCls != null) {
                XC_MethodHook homeOn = new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        setOnHome(true);
                    }
                };
                XC_MethodHook homeOff = new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        setOnHome(false);
                    }
                };
                XposedBridge.hookAllMethods(launcherCls, "onResume", homeOn);
                XposedBridge.hookAllMethods(launcherCls, "onPause", homeOff);
                XposedBridge.hookAllMethods(launcherCls, "onStop", homeOff);
                XposedBridge.log(TAG + "force: 已挂 Launcher.onResume/onPause 判定 Home");
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "force: 挂 Home 判定失败: " + t);
        }

        // ④ 窗口姿态：ROM 给任务栏窗口的 flags 里带着 FLAG_SLIPPERY(0x20000000)，
        // 触摸事件会直接穿透到下面的应用（实测长按任务栏反而点开了设置里的列表项）。
        // 同时 TaskbarBackgroundRenderer 在手机机型上算不出高度，底色整块不画。
        // 这两件事都在 fixTaskbarWindow 里直接改窗口参数 + 自绘底色，不依赖 ROM 的分支。
        final Class<?> taskbarCtx = findOptional(cl, "任务栏上下文",
                "com.android.launcher3.taskbar.TaskbarActivityContext");
        if (taskbarCtx != null) {
            hookFirstMethod(taskbarCtx, new String[]{"init"}, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    if (!forcePhone()) return;
                    fixTaskbarWindow(p.thisObject);
                }
            });
            // 建完窗口后 ROM 还会调 updateWindowLayout（旋转 / 尺寸变化），每次顺手再校一遍
            hookFirstMethod(taskbarCtx, new String[]{"updateWindowLayout"}, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    if (!forcePhone()) return;
                    clearSlippery(p.thisObject);
                }
            });
        }

        // ② 总闸：K0 必须在 OplusTaskbarManager 被 new 出来**之前**就是 true，
        // 否则构造器末尾那段 `if (!K0) return` 会把监听器、ImeStateManage.initState() 全部跳过，
        // 之后就算再改 K0 也只是半残。
        final Class<?> tis = findOptional(cl, "触摸交互服务",
                "com.android.quickstep.TouchInteractionService");
        if (tis == null) return;
        XposedBridge.hookAllMethods(tis, "onCreate", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                if (!forcePhone()) return;
                ensureTaskbarFeatureOn();
            }

            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                if (!forcePhone()) return;
                try {
                    final Object svc = p.thisObject;
                    // 注意：TaskbarManager / OplusTaskbarManager 两个类型名都以 TaskbarManager 结尾，
                    // 服务里可能同时有两个字段。先把所有候选都看一遍，**已经有一个非空的就不再建**。
                    java.lang.reflect.Field best = null;
                    for (java.lang.reflect.Field f : allFields(tis)) {
                        if (!f.getType().getName().endsWith("TaskbarManager")) continue;
                        f.setAccessible(true);
                        Object cur = f.get(svc);
                        if (cur != null) {
                            logOnce("force_has_mgr", "force: 服务里已经有任务栏管理器，跳过补建");
                            scheduleForceRecreate(cur, "module_force_existing");
                            return;
                        }
                        // 优先用更具体的那个字段落值
                        if (best == null
                                || f.getType().getName().endsWith("OplusTaskbarManager")) {
                            best = f;
                        }
                    }
                    if (best == null) {
                        logOnce("force_no_slot", "force: TouchInteractionService 上找不到 TaskbarManager 字段");
                        return;
                    }
                    final Class<?> otm = XposedHelpers.findClassIfExists(
                            "com.android.launcher3.taskbar.OplusTaskbarManager", cl);
                    if (otm == null) {
                        logOnce("force_no_otm", "force: 这个版本没有 OplusTaskbarManager");
                        return;
                    }
                    final Object inst = XposedHelpers.newInstance(otm, svc);
                    best.set(svc, inst);
                    XposedBridge.log(TAG + "force: 补建 OplusTaskbarManager 成功（K0 已置 true，构造器走完整路径）");
                    scheduleForceRecreate(inst, "module_force");
                } catch (Throwable t) {
                    XposedBridge.log(TAG + "force: 补建任务栏管理器失败: " + t);
                }
            }
        });

        // 诊断：看 ROM 的 recreateTaskbar 到底进没进来、走到哪一步
        try {
            final Class<?> otm2 = XposedHelpers.findClassIfExists(
                    "com.android.launcher3.taskbar.OplusTaskbarManager", cl);
            if (otm2 != null) {
                XposedBridge.hookAllMethods(otm2, "recreateTaskbar", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        // 系统设置页刚写完键就触发重建，模块这边还在 500ms 节流窗口里，
                        // 读到的是旧值 —— 重建出来的还是老样式。重建前先让缓存失效。
                        invalidateTransientCache();
                        XposedBridge.log(TAG + "diag recreateTaskbar 进入 profile=" + p.args[0]
                                + " reason=" + p.args[1] + " animate=" + p.args[2]
                                + " K0=" + k0Value() + " unlocked="
                                + fieldOf(p.thisObject, "mUserUnlocked"));
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        XposedBridge.log(TAG + "diag recreateTaskbar 返回 primary="
                                + fieldOf(p.thisObject, "mTaskbarActivityContext"));
                    }
                });
                Class<?> tm = XposedHelpers.findClassIfExists(
                        "com.android.launcher3.taskbar.TaskbarManager", cl);
                if (tm != null) {
                    XposedBridge.hookAllMethods(tm, "recreateSecondaryTaskbars", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam p) {
                            XposedBridge.log(TAG + "diag recreateSecondaryTaskbars reason=" + p.args[0]);
                        }
                    });
                }
                XposedBridge.hookAllMethods(otm2, "recreateSecondaryTaskbars", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        XposedBridge.log(TAG + "diag recreateSecondaryTaskbars reason=" + p.args[0]);
                    }
                });
                XposedBridge.hookAllMethods(otm2, "destroyExistingTaskbar", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        invalidateTransientCache();
                        XposedBridge.log(TAG + "diag destroyExistingTaskbar reason=" + p.args[0]
                                + " flag=" + p.args[1] + " 现有="
                                + fieldOf(p.thisObject, "mTaskbarActivityContext"));
                    }
                });
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "diag hook 安装失败: " + t);
        }

        XposedBridge.log(TAG + "hooked phone force-create（实验性）");
    }

    /** 补建后只排一次自动重试，避免反复初始化。 */
    private static volatile boolean sForceScheduled;

    /**
     * recreateTaskbar 开头那道 `if (!XXX.K0) { recreateSecondaryTaskbars(); return; }` 的开关类。
     *
     * 混淆名每个桌面版本都不一样（17.5.4 = rp3，17.5.5 = gp3），字段名固定是 `K0`，
     * 值在类的 <clinit> 里算一次（`uy.R1() && d01.G()`），之后只读不写、且不是 final，
     * 所以反射改一次就长期有效。
     *
     * 方向容易搞反：**K0 == true 才是「本机有主屏任务栏」**。
     * 手机上是 false，于是 recreateTaskbar 直接转去 recreateSecondaryTaskbars，
     * 主屏那条 `new TaskbarActivityContext(...)` 的路一次都不走。
     */
    private static final String[] K0_HOLDERS = {"rp3", "gp3", "tp3", "fp3", "op3", "dp3"};

    /** 读一下 K0 现在的真实值（诊断用）。 */
    private static String k0Value() {
        for (String name : K0_HOLDERS) {
            try {
                Class<?> c = XposedHelpers.findClassIfExists(name, sLoader);
                if (c == null) continue;
                java.lang.reflect.Field f = c.getDeclaredField("K0");
                f.setAccessible(true);
                return name + ".K0=" + f.getBoolean(null);
            } catch (Throwable ignored) {
            }
        }
        return "?";
    }

    /** 把「本机有主屏任务栏」总闸打开（K0 = true）。 */
    private static boolean ensureTaskbarFeatureOn() {
        for (String name : K0_HOLDERS) {
            try {
                Class<?> c = XposedHelpers.findClassIfExists(name, sLoader);
                if (c == null) continue;
                java.lang.reflect.Field f = c.getDeclaredField("K0");
                if (f.getType() != boolean.class) continue;
                f.setAccessible(true);
                boolean was = f.getBoolean(null);
                if (!was) f.setBoolean(null, true);
                logOnce("k0_" + name, "force: " + name + ".K0 " + was + " -> "
                        + f.getBoolean(null) + "（true 才走主屏任务栏）");
                return true;
            } catch (Throwable ignored) {
            }
        }
        logOnce("force_no_k0", "force: 没找到 K0 开关类（候选 "
                + java.util.Arrays.toString(K0_HOLDERS) + "）");
        return false;
    }

    /**
     * ROM 自己会在桌面 resume / 解锁 / 配置变化时调 recreateTaskbar，K0 打开后那条路自然通。
     * 但手机上的管理器可能是模块补建的，不一定还有人去戳它，所以补建后隔几秒主动来一次。
     * 只排一次，避免 onCreate 被重复触发时反复重建。
     */
    private static void scheduleForceRecreate(final Object mgr, final String reason) {
        if (sForceScheduled) return;
        sForceScheduled = true;
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        for (final int delay : new int[]{2500, 7000}) {
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!forcePhone()) return;
                    forceRecreate(mgr, reason + "_" + delay);
                }
            }, delay);
        }
    }

    /**
     * 调一次 `recreateTaskbar(null, reason, false)`。
     *
     * profile 传 null 是**故意**的：ROM 里是
     * `if (mUserUnlocked) { if (profile == null) profile = new TaskbarProfile(mContext); }`，
     * 传 null 它自己用 mContext 造一个，比我们反射造完再改字段干净。
     *
     * 第三个参数 false = 不强行销毁重建。传 true 会先 destroyExistingTaskbar 把刚建好的上下文拆掉，
     * 而这时 TaskbarControllers 还没接好，onDestroy 里直接 NPE。
     */
    private static void forceRecreate(final Object mgr, final String reason) {
        if (mgr == null) return;
        // 系统任务栏设置里「应用内显示任务栏」关掉时一律不建（见 romTaskbarOn）。
        if (!forcePhone()) return;
        ensureTaskbarFeatureOn();
        setBool(mgr, "mUserUnlocked", true);
        if (fieldOf(mgr, "mTaskbarActivityContext") != null) {
            logOnce("force_ok", "force: 主屏任务栏已经存在，不再重复建");
            return;
        }
        java.lang.reflect.Method target = findRecreate(mgr);
        if (target == null) {
            XposedBridge.log(TAG + "force: 找不到 recreateTaskbar(TaskbarProfile,String,boolean)");
            return;
        }
        try {
            target.setAccessible(true);
            target.invoke(mgr, new Object[]{null, reason, Boolean.FALSE});
        } catch (Throwable t) {
            XposedBridge.log(TAG + "force: recreateTaskbar(" + reason + ") 失败: "
                    + android.util.Log.getStackTraceString(unwrap(t)));
            return;
        }
        XposedBridge.log(TAG + "force: " + reason + " -> primary="
                + fieldOf(mgr, "mTaskbarActivityContext")
                + " contexts=" + fieldOf(mgr, "mTaskbarContexts"));
        attachUiController(mgr);
        fixTaskbarWindow(fieldOf(mgr, "mTaskbarActivityContext"));
    }

    /**
     * 给已经建好的主屏任务栏补挂 UIController。
     *
     * ROM 只在「建的时候 mActivity 非空」才会调
     * `applyUiControllerForDisplay(0, ctx)` → `createTaskbarUIControllerForActivity(mActivity)`。
     * 我们是抢在 Activity 之前建的栏，所以要自己补这一步，否则任务栏窗口虽然 shown=true，
     * 里面没有 TaskbarView 的内容，屏幕上就是一片透明。
     */
    private static void attachUiController(Object mgr) {
        if (mgr == null) return;
        Object ctx = fieldOf(mgr, "mTaskbarActivityContext");
        Object act = fieldOf(mgr, "mActivity");
        if (ctx == null || act == null) return;
        java.lang.reflect.Method m = findDeclared(mgr, "applyUiControllerForDisplay");
        if (m == null) {
            logOnce("force_no_applyui", "force: 找不到 applyUiControllerForDisplay，无法补挂 UIController");
            return;
        }
        try {
            m.setAccessible(true);
            m.invoke(mgr, 0, ctx);
            XposedBridge.log(TAG + "force: 已补挂 UIController -> " + act.getClass().getSimpleName());
        } catch (Throwable t) {
            XposedBridge.log(TAG + "force: 补挂 UIController 失败: "
                    + android.util.Log.getStackTraceString(unwrap(t)));
        }
    }

    /**
     * 手机强制建栏后，把窗口调成「能摸、有底」。
     *
     * 两处 ROM 不管的地方：
     *
     * ① 触摸：`TaskbarActivityContext.init` 里 flags = `isTransientTaskbar() ? 0x20840028 : 0x20800008`，
     *    两个都带 0x20000000（FLAG_SLIPPERY）——窗口画出来但触摸事件全部穿透给下面的应用。
     *    实测长按任务栏，事件落到设置列表里，直接把某一项点开了。
     *    正规做法是 `setTaskbarWindowTouchable(false)`，但那方法第一行就是 `wy.g1()` 特性闸，
     *    手机上恒 false 直接 return，改不动。所以这里直接改 mWindowLayoutParams.flags 再 updateViewLayout。
     *
     * ② 底色：`TaskbarBackgroundRenderer.draw` 用 `TaskbarDragLayer.getBackgroundHeight()` 算高度，
     *    而那个方法依赖 `mControllerCallbacks`（OplusTaskbarDragLayerController 才给它赋值），
     *    手机这条链没接上 → 高度恒 0 → 一个像素都不画，图标干压在应用内容上。
     *    这里不修那条链（改 ROM 内部状态风险大），直接给 DragLayer 挂个自绘 drawable：
     *    只在窗口底部「任务栏带」内画圆角矩形，颜色取主题 background，跟随深浅色。
     */
    private static void fixTaskbarWindow(final Object ctx) {
        if (ctx == null) return;
        sForceExpand = false;          // 新窗口一律按官方「默认隐藏」起步
        clearSlippery(ctx);
        scheduleIconEnsure(ctx);
        try {
            final android.view.View drag = (android.view.View)
                    XposedHelpers.callMethod(ctx, "getDragLayer");
            if (drag == null) return;
            sDragLayer = drag;
            scheduleFitWindow(ctx, drag);
            installStashGesture(ctx, drag);
            if (drag.getBackground() instanceof TaskbarBg) return;

            drag.setBackground(new TaskbarBg(ctx, drag));
            XposedBridge.log(TAG + "force: 已接管任务栏窗口 —— 触摸区 + 自绘底色"
                    + "（h=" + drag.getHeight() + " band=" + bandHeight(ctx, drag) + "）");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "force: 接管任务栏窗口失败: "
                    + android.util.Log.getStackTraceString(unwrap(t)));
        }
    }

    /**
     * 把任务栏窗口收成「内容那么高」，消掉窗口上方的触摸死区。
     *
     * 手机上强建出来的任务栏窗口比真正画出来的东西高一大截：
     * - 常驻布局窗口 420，只有底下 210 是图标带；
     * - 悬浮布局窗口 800，只有中间 294 是胶囊，上下都是 ROM 给「上滑呼出」留的手势区。
     *
     * 窗口是 NAVIGATION_BAR_PANEL + FLAG_NOT_TOUCH_MODAL，落在窗口矩形内的触摸不会再传给
     * 下面的应用 —— 于是窗口上方那一大片成了死区：应用底部点什么都没反应。ROM 在 Pad 上
     * 没这问题，因为那块手势区真的能上滑呼出任务栏；手机没有这条手势链，留着纯是死区。
     *
     * 所以只窗口矩形跟着内容收，**样式本身一个像素都不动**：图标尺寸、胶囊底色、圆角、
     * 收起动画全部还是 ROM 原版。
     */
    private static void scheduleFitWindow(final Object ctx, final android.view.View drag) {
        if (!forcePhone() || !isPhoneDevice()) return;
        final boolean floating = transientMode() == Cfg.TRANSIENT_FLOATING;
        Runnable r = new Runnable() {
            private int tries;

            @Override
            public void run() {
                try {
                    if (sFitDrag == drag) return;      // 同一个窗口只收一次
                    android.view.View bar = findTaskbarView(ctx, drag);
                    if (bar == null || bar.getHeight() <= 0 || drag.getWidth() <= 0) {
                        if (tries++ < 25) drag.postDelayed(this, 200);
                        return;
                    }
                    Object lp = fieldOf(ctx, "mWindowLayoutParams");
                    if (lp == null) return;
                    final int cur = XposedHelpers.getIntField(lp, "height");
                    final int barH = bar.getHeight();
                    // 悬浮：ROM 会让胶囊底边离窗口底边留一段（手势区）。这个留白必须在
                    // 改高度之前量，改完布局会重排，再量就是 0 了。
                    final int gap = floating ? Math.max(0, cur - bar.getBottom()) : 0;
                    final int wantH = barH + gap;
                    if (wantH <= 0 || wantH == cur) return;
                    sFitDrag = drag;
                    XposedHelpers.setIntField(lp, "height", wantH);
                    XposedHelpers.callMethod(ctx, "updateWindowLayout", "module_fit_height");
                    XposedBridge.log(TAG + "force: 任务栏窗口高度 " + cur + " -> " + wantH
                            + "（barH=" + barH + " gap=" + gap + " "
                            + (floating ? "悬浮" : "常驻") + "，消触摸死区）");
                    drag.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            android.view.View v = findTaskbarView(ctx, drag);
                            XposedBridge.log(TAG + "force: 收窗口后 dragH=" + drag.getHeight()
                                    + " bar=" + (v == null ? "null"
                                    : v.getTop() + ".." + v.getBottom()));
                        }
                    }, 1200);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + "force: 收窗口高度失败: " + t);
                }
            }
        };
        drag.postDelayed(r, 500);
    }

    /** 已经收过高度的 DragLayer（每次重建任务栏都是新 View，天然重置）。 */
    private static volatile android.view.View sFitDrag;

    /** 去掉 FLAG_SLIPPERY(0x20000000) 与 FLAG_NOT_TOUCHABLE(0x10)，让窗口真正收触摸。 */
    private static void clearSlippery(Object ctx) {
        try {
            Object lp = fieldOf(ctx, "mWindowLayoutParams");
            if (lp == null) return;
            int flags = XposedHelpers.getIntField(lp, "flags");
            int want = flags & ~0x20000000 & ~0x10;
            if (want == flags) return;
            XposedHelpers.setIntField(lp, "flags", want);
            XposedHelpers.callMethod(ctx, "updateWindowLayout", "module_touchable");
            XposedBridge.log(TAG + "force: 任务栏窗口 flags " + Integer.toHexString(flags)
                    + " -> " + Integer.toHexString(want));
        } catch (Throwable t) {
            XposedBridge.log(TAG + "force: 清 FLAG_SLIPPERY 失败: " + t);
        }
    }

    /**
     * 任务栏「可见带」的高度（px）。
     *
     * 悬浮（transient）任务栏的窗口高度是带高的 2 倍 —— 多出来那一半是留给胶囊上滑的行程，
     * 实测 420 = 2 × 210，而 210 正好等于窗口给系统报的 navigationBars inset。
     * 常驻任务栏窗口高度就等于带高。
     *
     * 注意：悬浮模式下窗口可能是 800 高（带 210 + 上滑行程），所以 h/2 只是个粗略兜底，
     * 真正画底色时优先用 TaskbarView 的位置（见 {@link TaskbarBg#draw}）。
     */
    private static int bandHeight(Object ctx, android.view.View drag) {
        int h = drag.getHeight();
        if (h <= 0) return 0;
        try {
            Object r = XposedHelpers.callMethod(ctx, "isTransientTaskbar");
            if (Boolean.TRUE.equals(r)) return h / 2;
        } catch (Throwable ignored) {
        }
        return h;
    }

    /**
     * 补一次图标提交。
     *
     * 手机强建任务栏时经常出现「窗口在、底色在，但一个图标都没有」：
     * `OplusTaskbarModelCallbacks.commitItemsToUI()` 第一句是
     * `if (mContext.isBindingItems()) { log("commitItemsToUI return isbinding"); return; }`
     * —— 我们插在 setActivity 里建栏，正好撞在 Launcher 自己那一轮绑定中间，
     * `mBindingItems` 被置 true 之后没人清，于是这次和以后每次提交都被吞掉，
     * `OplusTaskbarView` 永远是 0 个子 View。
     *
     * 这里把标志按回 false 再手动调一次提交，图标就回来了。
     */
    private static void ensureTaskbarIcons(final Object ctx, String why) {
        if (ctx == null) return;
        try {
            Object controllers = fieldOf(ctx, "mControllers");
            Object vc = controllers == null ? null : fieldOf(controllers, "taskbarViewController");
            Object view = vc == null ? null : fieldOf(vc, "mTaskbarView");
            int kids = (view instanceof android.view.ViewGroup)
                    ? ((android.view.ViewGroup) view).getChildCount() : -1;
            if (kids > 0) {
                logOnce("icons_ok", "force: 任务栏图标已就绪（" + kids + " 个）");
                return;
            }
            Object cb = vc == null ? null : fieldOf(vc, "mModelCallbacks");
            if (cb == null) {
                XposedBridge.log(TAG + "force: 找不到 OplusTaskbarModelCallbacks（" + why + "）");
                return;
            }
            setBool(ctx, "mBindingItems", false);
            java.lang.reflect.Method m = findDeclared(cb, "commitItemsToUI");
            if (m == null) {
                XposedBridge.log(TAG + "force: 找不到 commitItemsToUI");
                return;
            }
            m.setAccessible(true);
            m.invoke(cb);
            int after = (view instanceof android.view.ViewGroup)
                    ? ((android.view.ViewGroup) view).getChildCount() : -1;
            XposedBridge.log(TAG + "force: 补提交图标（" + why + "）" + kids + " -> " + after);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "force: 补提交图标失败（" + why + "）: "
                    + android.util.Log.getStackTraceString(unwrap(t)));
        }
    }

    /** 建栏后按几个时间点补提交图标，避开 Launcher 自己的绑定窗口。 */
    private static void scheduleIconEnsure(final Object ctx) {
        // 同一个上下文只排一次队（fixTaskbarWindow 会被 init / setActivity 多次调到）
        int id = System.identityHashCode(ctx);
        if (sIconEnsureFor == id) return;
        sIconEnsureFor = id;
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        long[] delays = {800, 2500, 6000};
        for (final long d : delays) {
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!forcePhone()) return;
                    ensureTaskbarIcons(ctx, "t+" + d);
                }
            }, d);
        }
    }

    private static int sIconEnsureFor;

    /**
     * 找真正的任务栏视图（图标带），用来定位底色矩形。
     *
     * 优先走控制器：`mControllers.taskbarViewController.mTaskbarView` 才是 ROM 自己
     * 往里塞图标的那一个。DragLayer 里还躺着一个空的 OplusTaskbarView 壳子
     * （vis=INVISIBLE、kids=0），按类名扫会先撞上它，位置对但高度/内容都是假的。
     */
    private static android.view.View findTaskbarView(Object ctx, android.view.View root) {
        try {
            Object controllers = fieldOf(ctx, "mControllers");
            Object vc = controllers == null ? null : fieldOf(controllers, "taskbarViewController");
            Object v = vc == null ? null : fieldOf(vc, "mTaskbarView");
            if (v instanceof android.view.View) return (android.view.View) v;
        } catch (Throwable ignored) {
        }
        if (!(root instanceof android.view.ViewGroup)) return null;
        android.view.ViewGroup g = (android.view.ViewGroup) root;
        android.view.View fallback = null;
        for (int i = 0; i < g.getChildCount(); i++) {
            android.view.View c = g.getChildAt(i);
            String n = c.getClass().getSimpleName();
            if (n.endsWith("TaskbarView")) {
                if (c instanceof android.view.ViewGroup
                        && ((android.view.ViewGroup) c).getChildCount() > 0) {
                    return c;
                }
                if (fallback == null) fallback = c;
            }
            android.view.View deep = findTaskbarView(ctx, c);
            if (deep != null) return deep;
        }
        return fallback;
    }

    /** 图标 alpha 自愈的日志上限。 */
    private static int sAlphaFixLogs;
    /** 任务栏绘制诊断日志上限。 */
    private static int sDrawLogs;
    /** 悬浮收起判据改写日志上限。 */
    private static int sStashLogs;

    /**
     * 悬浮任务栏此刻是否被「上滑呼出」临时展开。
     *
     * 手机上悬浮栏必须默认收起（ROM 本来就收起），只有用户在底部热区上滑/点一下才展开，
     * 展开后一段时间没碰、或者回桌面，再自动收起 —— 整个生命周期由这一个标记控制，
     * 样式和动画仍然全走 ROM 自己的状态机。
     */
    private static volatile boolean sForceExpand;
    /** 呼出后最后一次碰到任务栏的时间。 */
    private static volatile long sExpandTouchedAt;
    /** 呼出后多久没碰自动收起。 */
    private static final long EXPAND_IDLE_MS = 6000L;
    /** 底部热区里按下时的 Y / 时间。 */
    private static float sDownY;

    /** ROM 的 TaskbarStashController 实例，来自 StatePropertyHolder.setState 的 this$0。 */
    private static volatile Object sStashCtrl;

    /**
     * 桌面（Launcher）是否在前台。由 Launcher.onResume/onPause 维护，见 hookPhoneForceCreate ⑤。
     *
     * 默认 true：模块只跑在桌面进程里，进程起来的那一刻用户就在桌面上。
     * 建栏比 onResume 早，默认 false 的话第一次收起判断会被算成「在应用里」，
     * 结果一开机桌面上就多出一条任务栏压着悬浮 Dock。
     */
    private static volatile boolean sOnHome = true;
    /** 任务栏 DragLayer：Home 状态变化时让它重画一次底色。 */
    private static volatile android.view.View sDragLayer;

    private static void setOnHome(boolean on) {
        if (sOnHome == on) return;
        sOnHome = on;
        // 回桌面就把「呼出」状态清掉：桌面上用 ROM 自己的悬浮 Dock，别再多一条。
        if (on && sForceExpand) {
            sForceExpand = false;
            logOnce("expand_reset_home", "force: 回桌面，收起呼出的悬浮任务栏");
        }
        android.view.View v = sDragLayer;
        if (v != null) {
            try {
                v.postInvalidateOnAnimation();
            } catch (Throwable ignored) {
            }
        }
        // 悬浮布局：ROM 只在「底部上滑」那一下重算收起状态，手机没有这条手势，
        // 所以 Home ↔ 应用切换时主动让它按当前 flags 再算一次，栏才会跟着收起/展开。
        // 只动收起时机，样式和尺寸仍然全用 ROM 原版。
        if (forcePhone() && isPhoneDevice() && transientMode() == Cfg.TRANSIENT_FLOATING) {
            reapplyStash();
        }
        logOnce(on ? "home_on" : "home_off", "force: Home 状态 -> " + on);
    }

    /** 让 ROM 用当前的 flags 重新算一遍收起状态（带动画）。 */
    private static void reapplyStash() {
        final Object ctrl = sStashCtrl;
        if (ctrl == null) return;
        try {
            Object st = fieldOf(ctrl, "mState");
            if (!(st instanceof Long)) return;
            XposedHelpers.callMethod(ctrl, "applyState", ((Long) st).longValue());
        } catch (Throwable t) {
            logOnce("reapply_fail", "force: 重算收起状态失败 " + t);
        }
    }

    /** 桌面（Launcher）当前是否在前台。用它区分「在桌面」和「在应用里」。 */
    private static boolean isLauncherResumed(Object ctx) {
        return sOnHome;
    }

    /**
     * 任务栏是否已收起（ROM 状态机里的 `mIsStashed`）。
     *
     * 只为「图标 alpha 自愈」判断用：收起时任务栏本来就该是透明的，
     * 这时候去把 alpha 顶回 1 会把一条图标压在屏幕上。
     */
    private static boolean isStashedNow(Object ctx) {
        try {
            Object stash = sStashCtrl;
            if (stash == null) {
                Object controllers = fieldOf(ctx, "mControllers");
                stash = controllers == null ? null
                        : fieldOf(controllers, "taskbarStashController");
            }
            Object b = stash == null ? null : fieldOf(stash, "mIsStashed");
            return Boolean.TRUE.equals(b);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static float dp(android.content.Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density;
    }

    /**
     * 任务栏窗口的绘制钩子 —— 2.95 起不再画任何底色。
     *
     * 之前这里在任务栏带上铺一层 92% 不透明的主题背景色，在应用里就是一条
     * 盖住内容的浅色遮罩（就是用户反馈的「白色遮罩」）。现在任务栏完全透明，
     * 只留 ROM 自己的图标。
     *
     * 这个 Drawable 仍然挂在 TaskbarDragLayer 上，因为它是唯一「每帧都会跑到」
     * 的地方：手机强建的任务栏错过了一次 Home → 应用的状态切换，ROM 的
     * TaskbarLauncherStateController 把 TaskbarView 的 alpha 停在 0，图标整排透明。
     * 每次绘制时按回 1，就能自愈。
     */
    private static final class TaskbarBg extends android.graphics.drawable.Drawable {
        private final Object ctx;
        private final android.view.View drag;

        TaskbarBg(Object ctx, android.view.View drag) {
            this.ctx = ctx;
            this.drag = drag;
        }

        @Override
        public void draw(android.graphics.Canvas canvas) {
            // 兜底：目标状态已经变成「收起」时（比如回桌面），把呼出标记也清掉。
            if (sForceExpand && sOnHome) collapseTaskbar("回桌面");
            final boolean stashed = isStashedNow(ctx);
            if (sDrawLogs < 3) {
                sDrawLogs++;
                android.view.View v = findTaskbarView(ctx, drag);
                XposedBridge.log(TAG + "draw: dragH=" + drag.getHeight()
                        + " stashed=" + stashed + " home=" + isLauncherResumed(ctx)
                        + " bar=" + (v == null ? "null" : v.getTop() + ".." + v.getBottom()
                        + " ty=" + v.getTranslationY() + " a=" + v.getAlpha()
                        + " kids=" + (v instanceof android.view.ViewGroup
                        ? ((android.view.ViewGroup) v).getChildCount() : -1)));
            }
            if (stashed || isLauncherResumed(ctx)) return;
            final android.view.View barV = findTaskbarView(ctx, drag);
            if (barV != null && barV.getAlpha() < 1f) {
                barV.setAlpha(1f);
                if (sAlphaFixLogs < 3) {
                    sAlphaFixLogs++;
                    XposedBridge.log(TAG + "force: 图标容器 alpha 0 -> 1（不在桌面）");
                }
            }
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter cf) {
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSPARENT;
        }
    }

    /** 在整条继承链上按名字找方法（ROM 这些方法都是 private，getMethods 拿不到）。 */
    private static java.lang.reflect.Method findDeclared(Object o, String name) {
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (name.equals(m.getName())) return m;
            }
        }
        return null;
    }

    private static void setBool(Object o, String name, boolean v) {
        try {
            for (java.lang.reflect.Field f : allFields(o.getClass())) {
                if (!name.equals(f.getName())) continue;
                f.setAccessible(true);
                f.setBoolean(o, v);
                return;
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "force: 置 " + name + " 失败: " + t);
        }
    }

    private static void setFloat(Object o, String name, float v) {
        try {
            for (java.lang.reflect.Field f : allFields(o.getClass())) {
                if (!name.equals(f.getName())) continue;
                f.setAccessible(true);
                f.setFloat(o, v);
                return;
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "force: 置 " + name + " 失败: " + t);
        }
    }

    /** 找 `recreateTaskbar(TaskbarProfile, String, boolean)`；参数里有 null，不能用 XposedHelpers。 */
    private static java.lang.reflect.Method findRecreate(Object mgr) {
        try {
            for (java.lang.reflect.Method m : mgr.getClass().getMethods()) {
                if (!"recreateTaskbar".equals(m.getName())) continue;
                Class<?>[] ps = m.getParameterTypes();
                if (ps.length == 3 && ps[1] == String.class && ps[2] == boolean.class) return m;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** InvocationTargetException 的 message 永远是 null，真正的原因在 cause 里。 */
    private static Throwable unwrap(Throwable t) {
        if (t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null) {
            return t.getCause();
        }
        return t;
    }

    private static Object fieldOf(Object o, String name) {
        if (o == null) return null;
        try {
            for (java.lang.reflect.Field f : allFields(o.getClass())) {
                if (!name.equals(f.getName())) continue;
                f.setAccessible(true);
                return f.get(o);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Object taskbarContext() {
        try {
            return XposedHelpers.callStaticMethod(
                    XposedHelpers.findClass("com.android.launcher3.taskbar.TaskbarUtils", sLoader),
                    "getTaskbarActivityContext");
        } catch (Throwable t) {
            return null;
        }
    }

    /** 上一次看到的「任务栏存在」判定值，只在变化时打印。 */
    private static volatile int sLastTbPresent = -1;

    /**
     * 诊断：任务栏到底在「哪一步」被卡掉的。
     *
     * 17.5.5 的 TaskbarManager 把主屏硬编码排除了：
     *   shouldCreateTaskbarForDisplay(Display) → displayId == 0 直接 return false
     *   initializeTaskbarForDisplay(Display, String, boolean) → displayId == 0 直接 return
     * 而 `TaskbarStateUtils.isTaskbarPresent()` 又要先拿到 TaskbarActivityContext 才继续，
     * 拿不到就恒 false —— 长按菜单里的「任务栏设置」、上滑的悬浮任务栏都挂在这个判定上。
     *
     * 这组 hook **只打日志、不改任何行为**，用来在真机上确认卡在哪一步。
     */
    private void hookTaskbarDiag(ClassLoader cl) {
        final Class<?> mgr = findOptional(cl, "任务栏管理器",
                "com.android.launcher3.taskbar.TaskbarManager");
        if (mgr != null) {
            hookFirstMethod(mgr, new String[]{"shouldCreateTaskbarForDisplay"}, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Object d = p.args.length > 0 ? p.args[0] : null;
                        int id = -99;
                        if (d != null) id = (Integer) XposedHelpers.callMethod(d, "getDisplayId");
                        XposedBridge.log(TAG + "diag shouldCreateTaskbarForDisplay displayId=" + id
                                + " -> " + p.getResult());
                    } catch (Throwable ignored) { }
                }
            });
            hookFirstMethod(mgr, new String[]{"initializeTaskbarForDisplay"}, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        Object d = p.args.length > 0 ? p.args[0] : null;
                        int id = -99;
                        if (d != null) id = (Integer) XposedHelpers.callMethod(d, "getDisplayId");
                        XposedBridge.log(TAG + "diag initializeTaskbarForDisplay displayId=" + id);
                    } catch (Throwable ignored) { }
                }
            });
        }

        // 任务栏管理器是不是根本没被 new 出来（手机机型 feature 恒 false）
        final Class<?> otm = findOptional(cl, "Oplus 任务栏管理器",
                "com.android.launcher3.taskbar.OplusTaskbarManager");
        if (otm != null) {
            XposedBridge.hookAllConstructors(otm, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    XposedBridge.log(TAG + "diag OplusTaskbarManager 已创建");
                }
            });
        }

        // TaskbarProfile 构造：mDisplayId / mIsTaskbarPresent / mIsSmallScreen
        final Class<?> profile = findOptional(cl, "任务栏配置",
                "com.android.launcher3.taskbar.TaskbarProfile");
        if (profile != null) {
            XposedBridge.hookAllConstructors(profile, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        Object did = XposedHelpers.getObjectField(p.thisObject, "mDisplayId");
                        Object present = XposedHelpers.getObjectField(p.thisObject, "mIsTaskbarPresent");
                        Object small = XposedHelpers.getObjectField(p.thisObject, "mIsSmallScreen");
                        XposedBridge.log(TAG + "diag TaskbarProfile displayId=" + did
                                + " present=" + present + " small=" + small);
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "diag TaskbarProfile 读取失败: " + t);
                    }
                }
            });
        }

        // 最终判定：TaskbarStateUtils.isTaskbarPresent()（长按菜单 / 上滑都问它）
        final Class<?> utils = findOptional(cl, "任务栏状态工具",
                "com.android.launcher3.taskbar.TaskbarStateUtils");
        if (utils != null) {
            hookFirstMethod(utils, new String[]{"isTaskbarPresent"}, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    boolean v = Boolean.TRUE.equals(p.getResult());
                    int now = v ? 1 : 0;
                    if (now == sLastTbPresent) return;
                    sLastTbPresent = now;
                    boolean hasCtx = false;
                    try {
                        hasCtx = XposedHelpers.callStaticMethod(
                                XposedHelpers.findClass("com.android.launcher3.taskbar.TaskbarUtils", sLoader),
                                "getTaskbarActivityContext") != null;
                    } catch (Throwable ignored) { }
                    XposedBridge.log(TAG + "diag TaskbarStateUtils.isTaskbarPresent=" + v
                            + " hasActivityContext=" + hasCtx);
                }
            });
        }

        XposedBridge.log(TAG + "hooked 任务栏诊断（只打日志）");
    }

    /** 从 Settings.System 读取模块设置页写入的配置；Application 还没创建时返回 false，下次再试。 */
    private static boolean ensureLoaded() {
        return ensureLoaded(null);
    }

    /**
     * 从 Settings.System 读取模块设置页写入的配置。
     *
     * `hint` 是调用方手里现成的 Context。桌面在很早就问「有没有任务栏」
     * （DeviceProfile 构造），那时 `ActivityThread.currentApplication()` 还是 null，
     * 只靠它必然读不到配置；用参数里的 Context 才能让那次判断拿到真实开关值。
     */
    private static synchronized boolean ensureLoaded(android.content.Context hint) {
        if (sLoaded) return true;
        try {
            if (sApp == null && hint != null) {
                android.content.Context ac = hint.getApplicationContext();
                sApp = ac != null ? ac : hint;
            }
            if (sApp == null) {
                Class<?> at = Class.forName("android.app.ActivityThread");
                sApp = (android.content.Context) at.getMethod("currentApplication").invoke(null);
            }
            if (sApp == null) return false;
            // 记一行桌面版本，排查时先看这个，省得再来回问设备版本
            try {
                android.content.pm.PackageInfo pi = sApp.getPackageManager().getPackageInfo(PKG, 0);
                XposedBridge.log(TAG + "所在桌面版本 " + pi.versionName + " (" + pi.getLongVersionCode() + ")");
            } catch (Throwable ignored) {
            }
            android.content.ContentResolver cr = sApp.getContentResolver();
            sEnabled = android.provider.Settings.System.getInt(cr, Cfg.K_ENABLED, 0) == 1;
            final boolean forcePhone =
                    android.provider.Settings.System.getInt(cr, Cfg.K_FORCE_PHONE, 0) == 1;
            sForcePhone = forcePhone;
            sHideHandle = android.provider.Settings.System.getInt(cr, Cfg.K_HIDE_HANDLE, 0) == 1;
            // 模糊 / 圆角都以「手机强制开启任务栏」为前提 —— 设置页里它们挂在这个根开关下（关闭时置灰），
            // 这里同步成「根开关没开就一律不生效」，避免 UI 显示灰色但效果还在跑。
            final boolean blurRaw =
                    android.provider.Settings.System.getInt(cr, Cfg.K_BLUR, 0) == 1;
            sBlur = forcePhone && blurRaw;
            sBlurDepth = Cfg.clampBlur(android.provider.Settings.System.getInt(
                    cr, Cfg.K_BLUR_DEPTH, Cfg.DEF_BLUR_DEPTH));
            sHeight = Cfg.clamp(android.provider.Settings.System.getInt(cr, Cfg.K_HEIGHT, Cfg.DEF_HEIGHT));
            sIcon = Cfg.clamp(android.provider.Settings.System.getInt(cr, Cfg.K_ICON, Cfg.DEF_ICON));
            sTouch = Cfg.clamp(android.provider.Settings.System.getInt(cr, Cfg.K_TOUCH, Cfg.DEF_TOUCH));
            sDockGlowOn = android.provider.Settings.System.getInt(
                    cr, Cfg.K_DOCK_GLOW, Cfg.DEF_DOCK_GLOW) == 1;
            final boolean radiusRaw =
                    android.provider.Settings.System.getInt(cr, Cfg.K_RADIUS_DOCK_ON, 0) == 1;
            sRadiusDockOn = forcePhone && radiusRaw;
            sRadiusDock = Cfg.clampRadius(android.provider.Settings.System.getInt(
                    cr, Cfg.K_RADIUS_DOCK, Cfg.DEF_RADIUS_DOCK));
            sLoaded = true;
            XposedBridge.log(TAG + "config enabled=" + sEnabled + " forcePhone=" + sForcePhone + " hideHandle=" + sHideHandle
                    + " blur=" + sBlur + "(raw " + blurRaw + ")" + " blurDepth=" + sBlurDepth
                    + " h=" + sHeight + " icon=" + sIcon + " touch=" + sTouch
                    + " radiusDock=" + (sRadiusDockOn ? sRadiusDock + "dp" : "original")
                    + "(raw " + radiusRaw + ")");
            // ROM 侧的任务栏开关：ROM 自己的「有没有任务栏」判定会读这几个（默认都是 1）
            try {
                for (String k : new String[]{"enable_launcher_taskbar",
                        "enable_launcher_tools_longpress_entry",
                        "enable_launcher_tools_transient_entry"}) {
                    XposedBridge.log(TAG + "ROM 开关 " + k + " = "
                            + android.provider.Settings.System.getInt(cr, k, -1));
                }
            } catch (Throwable ignored) {
            }
            // 这两项在设置页里挂在「手机强制开任务栏」下面（根开关没开时置灰），
            // 所以配置里即使存着 1 也不会生效。日志里说清楚，免得当成 bug 查。
            if (!forcePhone && (blurRaw || radiusRaw)) {
                XposedBridge.log(TAG + "模糊/圆角已保存为开启，但根开关「手机强制开任务栏」没开 —— 按设计不生效");
            }
            return true;
        } catch (Throwable t) {
            XposedBridge.log(TAG + "load config failed: " + t);
            return false;
        }
    }

    /**
     * 自定义常驻任务栏尺寸。桌面里 TaskBarParam(j4.o) / TaskbarUtils 都通过
     * Resources.getDimension* 读取这几个 dimen，所以在资源读取处直接替换为设置页里的 dp 值。
     */
    private void hookSize(ClassLoader cl) {
        final HashMap<Integer, Integer> map = new HashMap<>();
        // 老版本（17.3.x / 17.3.12）能直接读到 R$dimen 的静态字段；
        // 17.5.4 起 R8 把 R 类内联掉了，com.android.launcher3.R$dimen 整个类消失，
        // 只能改成运行时按资源名解析 ID（资源名本身还在，见 resources.arsc）。
        Class<?> rDimen = XposedHelpers.findClassIfExists("com.android.launcher3.R$dimen", cl);
        if (rDimen != null) {
            putIds(map, rDimen, N_HEIGHT, T_HEIGHT);
            putIds(map, rDimen, N_ICON, T_ICON);
            putIds(map, rDimen, N_TOUCH, T_TOUCH);
        }
        final boolean lazy = map.isEmpty();
        if (lazy) {
            XposedBridge.log(TAG + "R$dimen 不可用，改为运行时解析资源名");
        }
        XC_MethodHook h = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                if (p.args.length != 1 || !(p.args[0] instanceof Integer)) return;
                final Resources res = (Resources) p.thisObject;
                HashMap<Integer, Integer> ids = idMap(lazy, map, res);
                if (ids == null) return;
                Integer type = ids.get(p.args[0]);
                if (type == null || !ensureLoaded() || !sEnabled) return;
                // 配置值等于「默认值」时一律不动，直接让系统用自己的资源。
                // 44 / 26 / 42 是按桌面 17.3.11 反汇编出来的原版值；换到别的版本
                // （实测 17.3.12）原版值可能已经变了，此时强行写回旧值会和 ROM 自己的
                // DeviceProfile 常量不一致，任务栏反复重新布局 → 渲染线程拿不到缓冲区
                // → 输入超时 ANR（日志里表现为 VRI[Taskbar]: handleResized abandoned!）。
                final int dp = overrideDp(type);
                if (dp < 0) return;
                float px = dp * res.getDisplayMetrics().density;
                Object r = p.getResult();
                if (r instanceof Float) {
                    p.setResult(px);
                    logApplied(type, dp, Math.round(px), "Resources." + p.method.getName());
                } else if (r instanceof Integer) {
                    boolean offset = "getDimensionPixelOffset".equals(p.method.getName());
                    int v = offset ? (int) px : Math.max(1, Math.round(px));
                    p.setResult(v);
                    logApplied(type, dp, v, "Resources." + p.method.getName());
                }
            }
        };
        XposedBridge.hookAllMethods(Resources.class, "getDimensionPixelSize", h);
        XposedBridge.hookAllMethods(Resources.class, "getDimensionPixelOffset", h);
        XposedBridge.hookAllMethods(Resources.class, "getDimension", h);

        // 17.5.x 起桌面读任务栏尺寸走的是 com.android.launcher3.ResourceUtils.getDimensionPx(ctx, id, dpi)：
        //   TaskbarUtils.getTaskbarHeightPx() -> ResourceUtils.getDimensionPx()
        // 它内部虽然也调 Resources.getDimensionPixelSize，但会再按「原始密度」缩放一次。
        // 直接接管这个入口更准，也不受那条缩放的干扰；找不到就只靠上面的 Resources hook。
        Class<?> resUtils = findOptional(cl, "尺寸读取入口", "com.android.launcher3.ResourceUtils");
        if (resUtils != null) {
            java.util.Set<XC_MethodHook.Unhook> unhooks = XposedBridge.hookAllMethods(
                    resUtils, "getDimensionPx", new XC_MethodReplacement() {
                @Override
                protected Object replaceHookedMethod(MethodHookParam p) throws Throwable {
                    try {
                        if (p.args.length == 3 && p.args[0] instanceof Context && p.args[1] instanceof Integer) {
                            final Resources r = ((Context) p.args[0]).getResources();
                            HashMap<Integer, Integer> ids = idMap(lazy, map, r);
                            if (ids != null) {
                                Integer type = ids.get(p.args[1]);
                                if (type != null && ensureLoaded() && sEnabled) {
                                    final int dp = overrideDp(type);
                                    if (dp >= 0) {
                                        int px = Math.max(1, Math.round(dp * r.getDisplayMetrics().density));
                                        logApplied(type, dp, px, "ResourceUtils.getDimensionPx");
                                        return px;
                                    }
                                }
                            }
                        }
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "getDimensionPx fallback: " + t);
                    }
                    return XposedBridge.invokeOriginalMethod(p.method, p.thisObject, p.args);
                }
            });
            XposedBridge.log(TAG + "hooked ResourceUtils.getDimensionPx=" + unhooks.size());
        }
        // 这里还没读过配置（第一次 getDimension 才懒加载），所以不能拿 sHeight 判断有没有开启自定义；
        // 真正的「是否生效」看后面 apply 那几条日志。
        XposedBridge.log(TAG + "hooked taskbar size, ids=" + (lazy ? "(lazy)" : map.keySet()));
    }

    /**
     * 配置里这一项要覆盖成多少 dp；等于默认值（= 不覆盖）时返回 -1。
     *
     * 单独抽出来，是因为 Resources 和 ResourceUtils 两个入口都要用同一套判断。
     */
    private static int overrideDp(int type) {
        final int dp = type == T_HEIGHT ? sHeight : type == T_ICON ? sIcon : sTouch;
        final int def = type == T_HEIGHT ? Cfg.DEF_HEIGHT
                : type == T_ICON ? Cfg.DEF_ICON : Cfg.DEF_TOUCH;
        return dp == def ? -1 : dp;
    }

    /** 三种尺寸各记一次「真的改写了」，用来确认 hook 命中；不刷屏。 */
    private static void logApplied(int type, int dp, int px, String via) {
        logOnce("apply" + type, "size 生效: "
                + (type == T_HEIGHT ? "高度" : type == T_ICON ? "图标" : "触控区")
                + " " + dp + "dp -> " + px + "px (" + via + ")");
    }

    /**
     * dimen ID 表：老版本直接用 R$dimen 读到的固定表，新版本第一次用的时候按资源名懒解析。
     *
     * 返回 null 表示还没解析出来（调用方直接放行，下次换个 Resources 再试）。
     */
    private static HashMap<Integer, Integer> idMap(boolean lazy, HashMap<Integer, Integer> fixed, Resources res) {
        if (!lazy) return fixed;
        HashMap<Integer, Integer> ids = sLazyDimenIds;
        if (ids != null) return ids;
        // 拿到的 Resources 可能不是桌面的（getDimension* 是全局 hook）。
        // 每次失败都重试的话，getIdentifier 会被每帧调用几千次，所以节流到 500ms 一次。
        final long now = android.os.SystemClock.uptimeMillis();
        if (now - sDimenResolveAt < 500L) return null;
        sDimenResolveAt = now;
        ids = resolveDimenIds(res);
        if (ids == null) return null;
        sLazyDimenIds = ids;
        XposedBridge.log(TAG + "dimen ids resolved: " + ids.keySet());
        return ids;
    }

    /** 懒解析出来的 dimen ID 表（R$dimen 不可用时用）。 */
    private static volatile HashMap<Integer, Integer> sLazyDimenIds;
    /** 上次尝试解析的时间，用来节流（失败时别每帧都 getIdentifier）。 */
    private static volatile long sDimenResolveAt;

    /**
     * 用 Resources.getIdentifier 按名字反查资源 ID。
     *
     * <p>拿到的 Resources 不一定是桌面自己的（Resources.getDimension* 是全局 hook），
     * 所以先用第一个名字探一下，取不到就返回 null，等下一次调用换一个 Resources 再试。
     */
    private static HashMap<Integer, Integer> resolveDimenIds(Resources res) {
        try {
            if (res.getIdentifier(N_HEIGHT[0], "dimen", PKG) == 0) return null;
            HashMap<Integer, Integer> m = new HashMap<>();
            addIds(m, res, N_HEIGHT, T_HEIGHT);
            addIds(m, res, N_ICON, T_ICON);
            addIds(m, res, N_TOUCH, T_TOUCH);
            return m.isEmpty() ? null : m;
        } catch (Throwable t) {
            return null;
        }
    }

    private static void addIds(HashMap<Integer, Integer> m, Resources res, String[] names, int type) {
        for (String n : names) {
            int id = res.getIdentifier(n, "dimen", PKG);
            if (id != 0) {
                m.put(id, type);
            } else {
                XposedBridge.log(TAG + "dimen not found: " + n);
            }
        }
    }

    private static void putIds(HashMap<Integer, Integer> map, Class<?> rDimen, String[] names, int type) {
        for (String n : names) {
            try {
                map.put(XposedHelpers.getStaticIntField(rDimen, n), type);
            } catch (Throwable t) {
                XposedBridge.log(TAG + "dimen not found: " + n);
            }
        }
    }

    /**
     * 任务栏「悬浮 / 常驻」切换。
     *
     * 17.5.5 反汇编出来的链路（两处，都得处理）：
     *
     * 1. 写：设置页 → {@code setTaskbarTransientState(int)}
     *      → {@code enableSetting("enable_launcher_tools_transient_entry", v == 1)}
     *      → {@code Settings.System.putInt(...)}
     *
     * 2. 读：{@code isTaskbarTransientState()} → {@code SettingsCache.getValue(uri, 1)}
     *      → {@code updateValue(uri, def)}：
     *        {@code if (uri.toString().startsWith("content://settings/system"))} 读 System，
     *        {@code else} 读 Secure。
     *      而 transient 的 uri 是 {@code Uri.parse("enable_launcher_tools_transient_entry")}，
     *      根本就没有 content:// 前缀 → 永远走 Secure 分支 → Secure 里没这个 key
     *      → 永远返回默认值 1（悬浮）。
     *
     * 这就是「设置里切了常驻，一点反应没有」的真正原因：**写 System、读 Secure，两头不通**。
     * 所以这里把读取源纠正回 Settings.System，与写入侧对齐。
     */
    private void hookConfig(ClassLoader cl) {
        final Class<?> cfg = XposedHelpers.findClass(
                "com.android.launcher3.taskbar.TaskbarSettingsConfig", cl);

        // 读取侧纠偏：把 transient 这个 key 的读取源从 Secure 掰回 System。
        //
        // 注意必须挂在 getValue 上而不是 updateValue 上：getValue 会先查 mKeyCache，
        // 命中就直接返回、根本不进 updateValue（实测就是这样——只挂 updateValue 时
        // 一条日志都不会出现），所以只能从这里拦。
        try {
            final Class<?> cacheCls = XposedHelpers.findClass(
                    "com.android.launcher3.util.SettingsCache", cl);
            XposedBridge.hookAllMethods(cacheCls, "getValue", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    Uri uri;
                    try {
                        uri = (Uri) p.args[0];
                    } catch (Throwable t) {
                        return;
                    }
                    final String key = uri == null ? null : uri.getLastPathSegment();
                    // 不是任务栏显示方式这个 key 就完全不管，让原方法照常跑（零开销）。
                    if (!"enable_launcher_tools_transient_entry".equals(key)) return;
                    try {
                        final int def = (Integer) p.args[1];
                        ContentResolver cr = (ContentResolver) XposedHelpers.getObjectField(
                                p.thisObject, "mResolver");
                        final int sys = Settings.System.getInt(cr, key, def);
                        int sec;
                        try {
                            sec = Settings.Secure.getInt(cr, key, -1);
                        } catch (Throwable t) {
                            sec = -1;
                        }
                        final boolean b = sys == 1;
                        final long now = android.os.SystemClock.uptimeMillis();
                        if (now - sTransientLogAt > 1000L) {
                            sTransientLogAt = now;
                            XposedBridge.log(TAG + "transient getValue: System=" + sys
                                    + " Secure=" + sec + " default=" + def
                                    + " -> " + (b ? "悬浮" : "常驻"));
                        }
                        p.setResult(b);
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "transient getValue 失败: " + t);
                    }
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook SettingsCache.getValue 失败: " + t);
        }

        // 原版逻辑：Pad + 手势导航（无导航栏）时，若存的值是「常驻」会被强制改写成悬浮，
        // 并调 setTaskbarTransientState(1) 写回。整段替换掉——手机上那条改写会把用户在
        // 系统任务栏设置页里选的「常驻」直接顶掉。
        //
        // 替换后只做一件事：把系统那一页写的值原样交回给 ROM，
        // 常驻就建常驻布局、悬浮就建悬浮布局，模块不掺和样式。
        XposedBridge.hookAllMethods(cfg, "isTaskbarTransientState", new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam p) throws Throwable {
                try {
                    // 构造函数里第一次问这个值时，ActivityThread.currentApplication()
                    // 可能还没就绪，直接抓 this 的 mContext 更稳，也能让后面所有读取都拿到。
                    if (sApp == null) {
                        try {
                            Object c = XposedHelpers.getObjectField(p.thisObject, "mContext");
                            if (c instanceof Context) {
                                sApp = ((Context) c).getApplicationContext();
                            }
                        } catch (Throwable ignored) { }
                    }
                    final int mine = effectiveTransient();
                    if (mine >= 0) {
                        final boolean floating = mine != Cfg.TRANSIENT_PERSISTENT;
                        logTransientCall(mine, floating);
                        logTransient("系统任务栏设置 -> " + (floating ? "悬浮" : "常驻"));
                        return floating;
                    }
                    Object cache = XposedHelpers.getObjectField(p.thisObject, "mSettingsCache");
                    Uri uri = (Uri) XposedHelpers.getStaticObjectField(
                            cfg, "URI_ENABLE_TASKBAR_TRANSIENT");
                    Object v = XposedHelpers.callMethod(cache, "getValue", uri, 1);
                    final boolean b = Boolean.TRUE.equals(v);
                    logTransientCall(mine, b);
                    logTransient("ROM -> " + (b ? "悬浮" : "常驻"));
                    return v;
                } catch (Throwable t) {
                    XposedBridge.log(TAG + "fallback to original: " + t);
                    return XposedBridge.invokeOriginalMethod(p.method, p.thisObject, p.args);
                }
            }
        });

        // 兜底：DisplayController.isTransientTaskbar 里，若 enableTaskbarPinning() 为 false
        // 会直接返回 true（永远悬浮），设置项根本不会被读到。17.5.5 当前是 true，
        // 但 ROM 以后改回 false 时这里能顶住。
        try {
            Class<?> ff = XposedHelpers.findClass(
                    "com.android.launcher3.config.FeatureFlags", cl);
            XposedBridge.hookAllMethods(ff, "enableTaskbarPinning", new XC_MethodReplacement() {
                @Override
                protected Object replaceHookedMethod(MethodHookParam p) throws Throwable {
                    if (!ensureLoaded() || !sForcePhone) {
                        return XposedBridge.invokeOriginalMethod(p.method, p.thisObject, p.args);
                    }
                    return Boolean.TRUE;
                }
            });
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook enableTaskbarPinning 失败: " + t);
        }

        XposedBridge.log(TAG + "hooked isTaskbarTransientState");
    }

    /**
     * 常驻任务栏：把布局切回系统自带的 `taskbar_override`，其余交给桌面自己。
     *
     * 这里曾经在 `StatePropertyHolder.setState` 入口把 flags 强制置 0（「永远不收起」），
     * 用来在**悬浮**布局下假装常驻。实测那样做的副作用很明确：输入法弹出时任务栏
     * 收不起来，直接压在键盘最后一行按键上；沉浸全屏也压不下去。
     *
     * 2.85 起不再这么干——真正的常驻布局本身就会在应用里一直展开，只在输入法、
     * 沉浸这些时机自己让位。所以这里只保留一个「记下 holder + 打 flags」的观察点，
     * 真正的开关在 {@link #hookConfig}：让 DisplayController.isTransientTaskbar 返回 false。
     */
    private void hookPersistent(ClassLoader cl) {
        final Class<?> holder = findOptional(cl, "任务栏收起状态机",
                "com.android.launcher3.taskbar.TaskbarStashController$StatePropertyHolder");
        if (holder == null) throw new IllegalStateException("找不到 StatePropertyHolder");

        final int n = hookFirstMethod(holder, new String[]{"setState"}, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                sStashHolder = p.thisObject;
                Object ctrl = fieldOf(p.thisObject, "this$0");
                if (ctrl != null) sStashCtrl = ctrl;
                if (p.args == null || p.args.length != 4) return;
                logStashFlags(p.args[2]);
            }
        });
        if (n == 0) throw new IllegalStateException("StatePropertyHolder 上没有 setState");

        hookTransientStash(holder);
        hookInsetsStrip(cl);

        // 诊断：常驻布局下任务栏窗口到底被算成多大。
        try {
            final Class<?> prof = findOptional(cl, "任务栏窗口尺寸",
                    "com.android.launcher3.taskbar.TaskbarProfile");
            if (prof != null) {
                XposedBridge.hookAllMethods(prof, "setWindowBounds", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        try {
                            Object r = p.args[0];
                            if (r != null) logOnce("tb_bounds", "taskbar window bounds=" + r);
                        } catch (Throwable ignored) { }
                    }
                });
            }
        } catch (Throwable ignored) { }

        // 诊断：桌面到底用了哪套布局（0x7f0d02c2=taskbar_override 常驻，0x7f0d02dc=transient）。
        try {
            final Class<?> tac = findOptional(cl, "任务栏上下文",
                    "com.android.launcher3.taskbar.TaskbarActivityContext");
            if (tac != null) {
                XposedBridge.hookAllConstructors(tac, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        try {
                            final int layout = XposedHelpers.getIntField(
                                    p.thisObject, "currentTaskbarLayout");
                            StringBuilder sb = new StringBuilder();
                            sb.append("currentTaskbarLayout=0x").append(Integer.toHexString(layout))
                                    .append(" (").append(layout == 0x7f0d02c2 ? "常驻" : "悬浮").append(")");
                            sb.append(" isTransientTaskbarLayout=")
                                    .append(XposedHelpers.callMethod(p.thisObject, "isTransientTaskbarLayout"));
                            for (String f : new String[]{"mIsTransientTaskbar", "mIsPinnedTaskbar",
                                    "mTaskbarHeight", "mTransientTaskbarHeight"}) {
                                try {
                                    sb.append(' ').append(f).append('=')
                                            .append(XposedHelpers.getObjectField(p.thisObject, f));
                                } catch (Throwable ignored) { }
                            }
                            XposedBridge.log(TAG + sb);
                        } catch (Throwable ignored) { }
                    }
                });
            }
        } catch (Throwable ignored) { }

        // 关键：布局到底按哪套建，最终由 DisplayController.isTransientTaskbar 决定。
        //
        // 17.5.5 的 DisplayController 不读「任务栏显示方式」那个设置值，它自己按
        // 「手势导航 + 是否固定」算，手机上算出来永远是 true，
        // 所以日志里始终是 currentTaskbarLayout=0x7f0d02dc（transient_taskbar_override），
        // 系统设置里选「常驻」也一点效果都没有。这里只把 ROM 自己的算法结果换成
        // 系统任务栏设置页里写的值，别的一概不动。
        try {
            final Class<?> dc = findOptional(cl, "显示控制器",
                    "com.android.launcher3.util.DisplayController");
            if (dc != null) {
                XposedBridge.hookAllMethods(dc, "isTransientTaskbar", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam p) {
                        final Object orig = p.getResult();
                        try {
                            logOnce("dc_transient", "DisplayController.isTransientTaskbar 原值="
                                    + orig + " navMode="
                                    + XposedHelpers.callStaticMethod(dc, "getNavigationMode",
                                    p.args[0]));
                        } catch (Throwable ignored) { }
                        final int mine = effectiveTransient();
                        if (mine == Cfg.TRANSIENT_UNSET) return;
                        final boolean floating = mine != Cfg.TRANSIENT_PERSISTENT;
                        if (!Boolean.valueOf(floating).equals(orig)) {
                            p.setResult(floating);
                            logOnce("dc_force_" + floating, "DisplayController.isTransientTaskbar -> "
                                    + floating + "（跟随系统任务栏设置）");
                        }
                    }
                });
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook isTransientTaskbar 失败: " + t);
        }

        XposedBridge.log(TAG + "hooked 常驻任务栏, setState=" + n);
    }

    /**
     * 悬浮任务栏在手机上的「上滑呼出」。
     *
     * ROM 的悬浮栏一收起就把窗口触摸区清空（`TaskbarInsetsController.updateInsetsTouchability`
     * 会把 touchableRegion 置空），手机又没有 Pad 上那条「底部上滑」手势链 ——
     * 结果就是：不收起来永远挂在屏幕上（用户看到的「一直常驻」），收起来又再也没法拉回来。
     *
     * 这里只补两件事，样式一律不动：
     * 1. 收起时给窗口留一条底部热区（否则触摸根本进不到任务栏窗口）；
     * 2. 热区里上滑或点一下 → 把 {@link #sForceExpand} 立起来，让状态机按「展开」算一次。
     * 展开后闲置 {@link #EXPAND_IDLE_MS} 或回桌面就自动收起，保持官方「默认隐藏」。
     */
    private void hookInsetsStrip(ClassLoader cl) {
        final Class<?> cls = findOptional(cl, "任务栏触摸区",
                "com.android.launcher3.taskbar.TaskbarInsetsController");
        if (cls == null) return;
        final int n = hookFirstMethod(cls, new String[]{"updateInsetsTouchability"}, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                try {
                    if (!forcePhone() || !isPhoneDevice()) return;
                    if (transientMode() != Cfg.TRANSIENT_FLOATING) return;
                    if (sOnHome || sForceExpand) return;
                    // 键盘弹着的时候绝对不能让这条热区压在键盘上，不然打字会被抢走。
                    if (sStashCtrl != null && boolField(sStashCtrl, "mIsImeShowing")) return;
                    if (p.args == null || p.args.length != 1 || p.args[0] == null) return;
                    final android.view.View drag = sDragLayer;
                    if (drag == null || drag.getHeight() <= 0 || drag.getWidth() <= 0) return;
                    final Object region = XposedHelpers.getObjectField(p.args[0], "touchableRegion");
                    if (!(region instanceof android.graphics.Region)) return;
                    final int h = drag.getHeight();
                    final int w = drag.getWidth();
                    final float d = drag.getResources().getDisplayMetrics().density;
                    // 热区必须避开系统手势区：底部约 34dp 是「上滑回桌面」的地盘，
                    // 从那儿起手的滑动会被系统直接吃掉（实测 2700 起手失败、2650 起手成功）。
                    // 所以热区悬在手势区【上方】，且只占中间 60% 宽，尽量少挡应用底部。
                    final int stripH = Math.round(32 * d);
                    final int bottomGap = Math.round(34 * d);
                    final int bottom = Math.max(0, h - bottomGap);
                    final int top = Math.max(0, bottom - stripH);
                    final int half = Math.round(w * 0.3f);
                    ((android.graphics.Region) region).set(
                            w / 2 - half, top, w / 2 + half, bottom);
                    XposedHelpers.callMethod(p.args[0], "setTouchableInsets", 3);
                } catch (Throwable ignored) {
                }
            }
        });
        XposedBridge.log(TAG + "hooked 悬浮触摸热区 updateInsetsTouchability=" + n);
    }

    /** 把悬浮任务栏叫出来：只是让 ROM 状态机重算一次，动画/尺寸/底色全 ROM 自己的。 */
    private static void expandTaskbar(String why) {
        if (sForceExpand) return;
        sForceExpand = true;
        sExpandTouchedAt = android.os.SystemClock.uptimeMillis();
        logOnce("expand_" + why, "force: 悬浮任务栏呼出（" + why + "）");
        reapplyStash();
        final android.view.View v = sDragLayer;
        if (v != null) {
            try {
                v.postInvalidateOnAnimation();
                v.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!sForceExpand) return;
                        final long idle = android.os.SystemClock.uptimeMillis() - sExpandTouchedAt;
                        if (idle < EXPAND_IDLE_MS) {
                            v.postDelayed(this, EXPAND_IDLE_MS - idle + 100L);
                            return;
                        }
                        collapseTaskbar("闲置");
                    }
                }, EXPAND_IDLE_MS + 100L);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 收起呼出的悬浮任务栏，回到官方「默认隐藏」。 */
    private static void collapseTaskbar(String why) {
        if (!sForceExpand) return;
        sForceExpand = false;
        logOnce("collapse_" + why, "force: 悬浮任务栏收起（" + why + "）");
        reapplyStash();
        final android.view.View v = sDragLayer;
        if (v != null) {
            try {
                v.postInvalidateOnAnimation();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 底部热区里的手势：**上滑**呼出悬浮任务栏（点一下不呼出）。
     *
     * 收起状态下窗口触摸区只剩底部那一条，落在里面的触摸只可能来自这个热区，
     * 所以这里直接吃掉，不给下面的应用。展开后立刻放手，图标点击全走 ROM。
     *
     * 注意：系统原版只有「底部上滑」这一条路径，点按是不呼出的（2.99 之前这里
     * 在 ACTION_UP 里无条件展开，用户点一下底部就弹出来，和系统行为不一致）。
     */
    private static void installStashGesture(final Object ctx, final android.view.View drag) {
        if (!forcePhone() || !isPhoneDevice()) return;
        try {
            XposedBridge.hookAllMethods(drag.getClass(), "dispatchTouchEvent", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    if (p.thisObject != drag) return;
                    // 系统任务栏设置里关掉「应用内显示任务栏」后，热区一步都不许再拦触摸。
                    if (!forcePhone()) return;
                    if (transientMode() != Cfg.TRANSIENT_FLOATING) return;
                    if (sOnHome) return;
                    if (sForceExpand) {
                        // 展开期间的任何触摸都算「还在用」，把自动收起往后推。
                        sExpandTouchedAt = android.os.SystemClock.uptimeMillis();
                        return;
                    }
                    if (!isStashedNow(ctx)) return;
                    if (p.args == null || p.args.length == 0
                            || !(p.args[0] instanceof android.view.MotionEvent)) return;
                    final android.view.MotionEvent ev = (android.view.MotionEvent) p.args[0];
                    switch (ev.getActionMasked()) {
                        case android.view.MotionEvent.ACTION_DOWN:
                            sDownY = ev.getY();
                            p.setResult(true);
                            break;
                        case android.view.MotionEvent.ACTION_MOVE:
                            if (sDownY - ev.getY() > 12 * drag.getResources()
                                    .getDisplayMetrics().density) {
                                expandTaskbar("上滑");
                            }
                            p.setResult(true);
                            break;
                        case android.view.MotionEvent.ACTION_UP:
                            // 只认上滑：MOVE 很少的快速一划也要判一次，点按则什么都不做。
                            if (sDownY - ev.getY() > 12 * drag.getResources()
                                    .getDisplayMetrics().density) {
                                expandTaskbar("上滑");
                            }
                            p.setResult(true);
                            break;
                        case android.view.MotionEvent.ACTION_CANCEL:
                            p.setResult(true);
                            break;
                        default:
                            break;
                    }
                }
            });
            XposedBridge.log(TAG + "force: 已装悬浮呼出手势");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "force: 装悬浮呼出手势失败: " + t);
        }
    }

    /**
     * 悬浮 + 手机：让 ROM 自带的悬浮任务栏在应用里出现。
     *
     * ROM 判断「要不要把整条任务栏推到窗口下沿之外」，靠的是
     * `TaskbarStashController$StatePropertyHolder` 里那个 `LongPredicate`（`test(flags)`，
     * true = 收起）。Pad 上收起来之后可以「底部上滑」再拉回来，手机没有这条手势通道，
     * 于是选了悬浮之后任务栏永远藏在屏幕外 —— 这就是「没有悬浮样式」。
     *
     * 这里只改「什么时候收起」，不碰任何外观：
     * - 桌面上仍然收起（桌面底部是 OplusHotseat 悬浮 Dock，别叠两层图标）；
     * - 应用里展开，显示 ROM 原版的悬浮胶囊（尺寸、底色、圆角全部由 ROM 自己画）；
     * - 输入法弹出时按 ROM 原判据让位（flags 位 0x20 = mIsImeShowing），别压在键盘上。
     *
     * 常驻布局不走这里：常驻本来就在应用里一直展开，只由 ROM 自己的 pinned 逻辑管。
     */
    private void hookTransientStash(Class<?> holder) {
        Class<?> cond = null;
        for (java.lang.reflect.Field f : allFields(holder)) {
            if (java.util.function.LongPredicate.class.isAssignableFrom(f.getType())) {
                cond = f.getType();
                break;
            }
        }
        if (cond == null) {
            XposedBridge.log(TAG + "hookTransientStash: 没找到收起判据类，悬浮将沿用 ROM 行为");
            return;
        }
        final int n = hookFirstMethod(cond, new String[]{"test"}, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                if (!forcePhone() || !isPhoneDevice()) return;
                if (transientMode() != Cfg.TRANSIENT_FLOATING) return;
                if (p.args == null || p.args.length != 1 || !(p.args[0] instanceof Long)) return;
                final long flags = (Long) p.args[0];
                // 用户从底部热区把悬浮栏叫出来了：这一轮判据直接判「不收起」。
                // 输入法（0x20）和桌面仍然让 ROM 自己算。
                if (sForceExpand && !sOnHome && (flags & 0x20L) == 0) {
                    p.setResult(false);
                    return;
                }
                final boolean rom = Boolean.TRUE.equals(p.getResult());
                // 2.96：先完全放行 ROM 的判据，把真实 flags / 结果观察清楚。
                if (sStashLogs < 12) {
                    sStashLogs++;
                    XposedBridge.log(TAG + "diag 收起判据 flags=0x" + Long.toHexString(flags)
                            + " rom=" + rom + "（home=" + sOnHome + "）");
                }
            }
        });
        XposedBridge.log(TAG + "hooked 悬浮常显判据 " + cond.getName() + " test=" + n);
    }

    /**
     * 任务栏销毁兜底：切「悬浮 / 常驻」时不再把桌面打死。
     *
     * ROM 的链路是：设置项变化 → {@code OplusTaskbarManager.i} → {@code recreateTaskbar}
     * → {@code destroyExistingTaskbar} → {@code TaskbarActivityContext.onDestroy}
     * → {@code TaskbarControllers.onDestroy} → {@code OplusTaskbarAllAppsController.onDestroy}。
     * 最后这一步在手机上会踩到 `mControllers == null`：
     * 我们抢在 Activity 之前把任务栏建出来，控制器组只装了一半就没人补了。
     * 于是直接 NPE，整个桌面进程被杀 —— 表现就是「一选悬浮，系统桌面崩溃」。
     *
     * 这里只把这一步的异常吞掉：控制器组不完整时跳过它的清理，销毁链其余部分照常跑，
     * recreateTaskbar 之后就能按新的布局重新建栏。
     */
    private void hookTaskbarDestroyGuard(ClassLoader cl) {
        final Class<?> allApps = findOptional(cl, "任务栏全部应用控制器",
                "com.android.launcher3.taskbar.allapps.OplusTaskbarAllAppsController");
        if (allApps == null) return;
        final int n = XposedBridge.hookAllMethods(allApps, "onDestroy", new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam p) {
                // 控制器组字段存在但为 null 时，原方法第一句就会 NPE，
                // 干脆连调用都省掉。字段名被混淆过，按类型找。
                boolean hasField = false;
                Object controllers = null;
                try {
                    for (java.lang.reflect.Field f : allFields(p.thisObject.getClass())) {
                        if (!f.getType().getName().endsWith("TaskbarControllers")) continue;
                        hasField = true;
                        f.setAccessible(true);
                        controllers = f.get(p.thisObject);
                        break;
                    }
                } catch (Throwable ignored) { }
                if (hasField && controllers == null) {
                    logOnce("destroy_guard_null",
                            "force: 任务栏销毁时控制器组为空，跳过 AllApps 清理（防止桌面崩溃）");
                    return null;
                }
                try {
                    return XposedBridge.invokeOriginalMethod(p.method, p.thisObject, p.args);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + "force: 任务栏销毁异常已吞掉: "
                            + android.util.Log.getStackTraceString(unwrap(t)));
                    return null;
                }
            }
        }).size();
        XposedBridge.log(TAG + "hooked AllApps.onDestroy guard=" + n);
    }

    /** 让 Pad 的任务栏设置页显示「任务栏显示方式」菜单。 */
    private void hookSettingsPage(ClassLoader cl) {
        // 17.5.4 把这一页从 Fragment 改成了 LauncherTaskbarSettingActivity + 混淆 fragment，
        // 原来的 mTaskbarTransientSwitch / initPreference 都没了，暂时不做接管（只影响
        // 「Pad 设置里那个菜单是否出现」，不影响任何实际功能）。
        Class<?> frag = findOptional(cl, "任务栏设置页菜单",
                "com.android.launcher.settings.LauncherTaskbarSettingFragment");
        if (frag == null) return;
        XC_MethodHook show = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                try {
                    Object pref = XposedHelpers.getObjectField(p.thisObject, "mTaskbarTransientSwitch");
                    if (pref != null) XposedHelpers.callMethod(pref, "setVisible", true);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + "show menu failed: " + t);
                }
            }
        };
        XposedBridge.hookAllMethods(frag, "initPreference", show);
        XposedBridge.hookAllMethods(frag, "updateTaskbarTransientState", show);
        XposedBridge.log(TAG + "hooked settings fragment");
    }
}
