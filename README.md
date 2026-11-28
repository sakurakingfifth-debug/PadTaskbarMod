# PadTaskbarMod（LSPosed 模块）
作用：系统桌面 `com.android.launcher` 在 Pad 上显示「任务栏显示方式」并可在 悬浮/常驻 间切换。

## 构建
Android Studio 打开本目录 → Build > Build APK。
minSdk 36（Android 16+）/ targetSdk 37（Android 17）/ compileSdk 37；需要 AGP 9.2.1、Gradle 9.4.1（`gradle/wrapper/gradle-wrapper.properties` 已指定）、JDK 17，并在 SDK Manager 里安装 Android 17（API 37）平台与 Build-Tools，Android Studio 需使用能支持 AGP 9.2 的较新版本。
需联网拉取依赖：Xposed API 来自 https://api.xposed.info/，设置页用到 AppCompat 1.7.0 与 Material Components 1.12.0）。
1.35 已在 AGP 9.2.1 + Gradle 9.4.1 + Android Studio 自带 JDK（`D:\AndroidStudio\jbr`）上构建通过，
产物 `app/build/outputs/apk/debug/app-debug.apk`（debug 签名，可直接安装）。
**构建需要联网**：`--offline` 会缺 `kotlin-build-tools-impl`（AGP 9.2 自带 Kotlin，只 apply `org.jetbrains.kotlin.plugin.compose`）。

## 使用
1. 安装 APK，LSPosed 管理器里启用模块，作用域勾选「系统桌面 (com.android.launcher)」。
2. 强行停止系统桌面（或重启）。
3. 打开模块设置页 →「其他 → 功能」→ 开关「常驻任务栏」：
   - **开**：应用内始终显示整条通栏任务栏（系统原生的 `taskbar_override` 布局，`0x7f0d02c2`），
     紧贴屏幕底边、横跨整宽；输入法弹出时自动隐藏让位，多任务 / 旋转都正常。
     应用窗口会按任务栏高度让出底部 inset，不会压住内容。
   - **关**：保持系统默认的悬浮样式，平时自动收起，从底部上滑呼出。
4. 改完点「保存并重启系统桌面」。
5. 桌面（Home）底部的 Dock 属于 `OplusHotseat`，和应用内的 Taskbar 不是同一个视图，模块不改它。

## 说明
- 虚拟按键导航下系统本来就只能常驻，菜单会提示无法设为悬浮，这是原版逻辑，未改动。
- 实测环境：ColorOS 17 / 系统桌面 17.5.5（420 dpi / 手势导航 / 平板）。
- 日志搜索 `[PadTaskbarMod]`（LSPosed 日志页）。

## 设置页（模块主页面，内置 PUI / Material 3 Expressive 两套主题）
从桌面图标或 LSPosed 模块列表的「设置」进入：
- 大标题折叠顶栏、32dp 大圆角卡片、色调分层，配色跟随壁纸（Android 12+ 动态取色），深色模式自动适配。
- 顶部「常驻任务栏预览」：按 0.6 倍实时绘制高度 / 触控区 / 图标，调节滑块时同步变化，触控区的上下边缘会平滑地上下移动；超出任务栏高度的部分会像桌面里一样被裁切。
- 「启用自定义尺寸」开关（点整张卡片即可切换）；关闭时滑块置灰，预览显示原版尺寸。
- 三个独立滑块：任务栏高度 / 图标大小 / 触控区大小（只改上下方向的高度，左右宽度即图标间距保持原版），各 20–100 dp，带数值胶囊、−/+ 微调和触感反馈。
- 「桌面 Dock 栏模糊背景」卡片：只有一个开关（模糊强度由系统材质模糊参数决定，桌面没有暴露按视图调节的入口）。详见下文。
- 不合理的组合（触控区小于图标、超过任务栏高度等）会弹出提示卡片。
- 「保存并重启系统桌面」「仅保存」「恢复原版」「强制停止系统桌面」，结果用 Snackbar 提示。
- 「其他 → 关于」两组入口：**GitHub 项目**（浏览器打开仓库）、**软件更新**（进入独立的更新页）。
- 原版数值：高 44 dp、图标 26 dp、触控区 42 dp。

### 顶部渐变模糊（参考 ColorOS 17「关于本机」）
首页内容延伸到状态栏下方，滚动到屏幕顶部的内容会被虚化并渐隐，越靠上越模糊，向下逐渐变清晰：
- `Modifier.progressiveTopBlur()`（`PuiTopBlur.kt`）用 `RuntimeShader`（AGSL）逐像素算半径：
  `r = maxR * t * (2 - t)`，`t = 1 - y/blurH` —— 半径只取决于像素的 y 坐标，所以不管怎么滚动，
  顶部那一段始终是模糊的；48 次黄金角螺旋采样 + 抖动把色带打散成细腻颗粒，`r < 0.75` 直接返回原像素。
- 挂在 `HorizontalPager` 的 `graphicsLayer` 上，只影响绘制、不影响触摸；上面再叠一层 `PuiTopFade`（surface 渐隐遮罩）保证标题可读。
- 两套主题共用同一套实现（`TopGradientBlur.kt` 已于 1.74 删除）。曾试过的「复制内容 + `Modifier.blur`」「降采样 + 放大」
  两条路都不成立：前者重影、后者放大根本没生效，而 `GraphicsLayer.toImageBitmap()` 是 suspend，`drawWithContent` 里用不了。
- 调参：`rememberPuiTopBlurHeight()` = 状态栏 + 64dp；最大模糊半径 `maxR = 28dp`；遮罩起始透明度见 `topAlpha`。

### 设计语言：两套主题（PUI / Material 3 Expressive）

参考 MC3 组件示例 APK 的组件语言重做了整套界面结构，并内置两套主题，
在「其他设置 → 主题」里切换（存 `padtaskbar_theme`，0 = Expressive，1 = PUI）。

**两套独立实现（不共用骨架）**

| | Expressive（`ExpressiveUi.kt`） | PUI（`PuiUi.kt`） |
|---|---|---|
| 分组方式 | **一项一张卡**，卡片自带标题 | **一张卡装一组行**，卡内 1dp 分隔线 |
| 分组标题 | 无（标题在卡里） | 灰色小字，位于卡片上方 |
| 行内图标 | 40dp 彩色方块容器 | 24dp **duotone** 图标（低透明度实心块 + 实色描边），无容器 |
| 开关行 | 标题 + 说明 + 开关 | 图标 + 标题 + 说明 + 开关 |
| 滑块行 | 标签 + 数值胶囊 + 滑块 | 图标 + 标签 + **主色数值** + 通栏滑块 |
| 按钮 | 胶囊（56dp 高） | 矩形 12dp 圆角（50dp 高）+ 灰底幽灵按钮 |
| 底栏 | 图标与文字**横排**，`secondaryContainer` 指示块 | 图标在上文字在下**竖排**，`PuiFloatingNavBar`（无指示块、跟手拖动、触点光效） |
| 主题选择 | 并排两个色卡 | 列表两行 + 右侧绿勾 |

两者只共享：`UiState`、`AppTheme` 的主题令牌、`progressiveTopBlur`（顶部模糊）。

**各自的令牌（`AppTheme.kt`）**
- 分组：`SectionHeader`（灰色小字）+ 一组卡片；页面按「预览 / 尺寸 / 外观」「主题 / 功能 / 操作」分组；
- 行内图标：`RowIcon`（40dp 圆角方形容器 + 22dp 图标，`primaryContainer` 底）；
- 开关行：图标 + 标题 + 说明 + 右侧开关；滑块行：图标 + 标签 + 数值胶囊 + 滑块；
- 卡片：`MaterialTheme.shapes.extraLarge` 圆角，20dp 内边距，卡片间距 12dp。

**PUI 令牌**
- 配色：背景 `#F6F8F7`、**卡片纯白**、主色 OPPO 绿 `#00A05A`、`primaryContainer` 浅绿；
- 字阶：页面标题 28sp Bold、卡片标题 18sp SemiBold、正文 13sp；
- 圆角：卡片 24dp、小容器 12dp；
- 开关行不做整块变色（白卡 + 绿开关）；底部导航白底 + 浅绿指示块。

**Expressive 令牌**
- 配色：动态取色（跟随壁纸）；
- 字阶：页面标题 40sp Bold、卡片标题 22sp Bold、正文 14sp；
- 圆角：卡片 32dp；
- 开关行开启时整块变 `secondaryContainer`；底部导航 `surfaceContainer` + `secondaryContainer` 指示块。


整个设置页按 M3 Expressive 的观感实现（官方 `MaterialExpressiveTheme` / `MotionScheme`
在 material3 1.4.0 里是 internal，所以手写了等价的主题参数）：

- **字阶**：页面标题 `displaySmall` 40sp Bold（字距 -1sp），卡片标题 `titleLarge` 22sp Bold，
  正文 14sp/21sp —— 比默认 M3 更大更紧；
- **形状**：卡片统一 32dp 圆角，按钮 / 指示块 / 数值胶囊全部是胶囊形；
- **用色块表达状态**：开关卡片开启时整块变 `secondaryContainer`，关闭回 `surfaceContainerHigh`
  （`animateColorAsState` + 弹簧）；预览卡用 `surfaceContainerHighest` 做浅底；
- **按钮**：主操作 56dp 高的整宽胶囊 `Button`，次级 `FilledTonalButton`，危险/恢复用 `OutlinedButton`；
- **动效**：指示块位移、开关卡片换色都用低阻尼弹簧（`spring(0.6, 420)` / `spring(0.8, 600)`）。

### 技术栈：Jetpack Compose

设置页已从「XML + View」整体重写为 **Jetpack Compose**：

- `MainActivity.kt`：只负责读配置 / 写配置 / 重启桌面 / 权限，用 `ComposeView` 承载界面；
- `UiState.kt`：`mutableStateOf` 状态容器，Activity 写入、Compose 读取；
- `SettingsScreen.kt`：全部界面（两页 + 液态玻璃底栏 + 预览 + 卡片 + 滑块）；
- 主题走 Material 3 动态取色（Android 12+ 跟随壁纸），XML 主题只留窗口属性。

> **为什么没上 Compose Multiplatform**：本项目只有 Android 一个目标（LSPosed 模块，无 iOS / 桌面端），
> CMP 的价值在于共享 UI，这里用不上；而且 `org.jetbrains.kotlin.multiplatform` 与 `org.jetbrains.compose`
> 插件不在本机 Gradle 缓存里，离线构建拿不到。改用 AGP 内置 Kotlin + `org.jetbrains.kotlin.plugin.compose`。

### 两个页面 + 底部悬浮栏

设置页拆成两页，用 `HorizontalPager` 承载，底部是**液态玻璃底栏**（参考
[Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) 的 `LiquidBottomTabs`）：

- 选中项是 Material 3 Expressive 的**胶囊指示块**（`secondaryContainer`），位移走低阻尼弹簧
  （`spring(dampingRatio = 0.6f, stiffness = 420f)`，等价官方 `MotionScheme.expressive`）；
  选中项图标/文字用 `onSecondaryContainer`，未选中 `onSurfaceVariant`；
  容器是 `surfaceContainer` 胶囊 + 3dp elevation —— **不再是玻璃/模糊样式**；
- 两页也可以左右滑动切换（`HorizontalPager` 自带），点 tab 会 `animateScrollToPage`。

配置保存在 Settings.System（键名见 Cfg.java），桌面进程启动时读取一次，所以每次修改后都要重启桌面。
- 写入：优先使用「修改系统设置」权限（首次保存会跳转到授权页）；没有授权时自动改用 root 的 `settings put system`。
- 强制停止：使用 root 的 `am force-stop com.android.launcher`；无 root 时会打开系统桌面的应用信息页，请手动点「强行停止」。

## 应用图标
自适应图标（`mipmap-anydpi-v26/ic_launcher*.xml`）：紫色渐变底 + 浮动的圆角胶囊任务栏（四个应用图标，第三个为强调色）+ 底部手势条；
带单色层（`ic_launcher_monochrome.xml`），Android 13+ 主题图标会跟随壁纸取色。

## 多语言
界面文字全部在字符串资源里，随系统语言自动切换（无需应用内设置）：
- `values/strings.xml`：English（默认，系统语言不在下列语言时使用）
- `values-zh/strings.xml`：简体中文
- `values-zh-rTW/strings.xml`、`values-zh-rHK/strings.xml`：繁體中文（台湾 / 香港）
包含界面、提示、无障碍描述、应用名，以及 LSPosed 模块列表里的模块描述。
新增语言：复制 `values/strings.xml` 到 `values-<语言代码>/`（如 `values-ja`、`values-ko`），翻译即可，无需改代码。
预览图例会在窄屏或较长的译文下自动缩小字号以放得下。

## 已修复
- 旋转屏幕后三个滑块（高度 / 图标 / 触控区）被重置成同一个值：三行滑块共用同一份布局、id 相同，系统自动恢复视图状态时会把同一个状态灌给三个滑块。
  现已对滑块行关闭系统的自动状态保存，改由 `onSaveInstanceState` 保存和恢复三个数值与各开关。

## 版本记录
每次修改递增一次版本号（`app/build.gradle` 的 `versionCode` / `versionName`），页面底部状态卡也会显示当前版本。
- 2.87（188）：**新增「软件更新」独立页 + GitHub 项目入口**（参考 PUIInstaller 的关于页）。
  - 设置页「其他 → 关于」两行：GitHub 项目、软件更新；副标题显示当前版本。
  - 更新页是独立的 `UpdateActivity`：顶部渐变横幅 + 信息卡（当前版本 / 最新版本 / 状态）+
    更新说明卡 + 底部三个圆形操作（检查更新 / 下载 APK / GitHub）。打开即自动查一次。
  - 取数走 GitHub Releases：先打 `api.github.com/.../releases/latest`（拿 tag、正文、APK 直链），
    403 / 超限 / 被代理拦掉时退回 `/releases/latest` 的 302 解析 + `expanded_assets` 正则捞 APK，
    这条路不占 API 配额，代价是拿不到正文。
  - 版本比较只看 versionName 的数字段（`2.87` 与 `2.87.0` 视为同一版），不为了比大小先下 28MB。
  - 下载走系统 `DownloadManager`（通知栏点击安装），下载器不可用时退回浏览器。
  - 四种语言的文案都补齐；更新页跟随设置页的主题选择与深浅色。
- 2.86（187）：**「常驻任务栏」真正生效，并做成设置页里的开关**。
  - 设置页「其他 → 功能」第一项换成 **常驻任务栏**（`persistent_title`），关掉就是系统原生的悬浮样式
    （平时自动收起，从底部上滑呼出）。四种语言都补了文案。
  - 底层不再拦 `TaskbarStashController$StatePropertyHolder.setState` 的 flags，也不再往
    `TaskbarStashController.updateStateForFlag` 上挂日志；常驻完全由
    `DisplayController.isTransientTaskbar` 返回 `false` 决定，收起/展开、输入法让位、
    多任务、旋转全部交回桌面自己的状态机。
  - 实测（17.5.5 / 420dpi / 手势导航）：应用内是**通栏**常驻任务栏，紧贴底边；
    `dumpsys window displays` 的 `navigationBars` inset 变成 `[0,1564][2520,1680]`（116px = 44dp），
    说明应用窗口已经让出了任务栏高度，不会压内容；输入法弹出时任务栏自动隐藏，不盖键盘。
  - 桌面（Home）仍然是 `OplusHotseat` 的悬浮 Dock，模块不动它——系统本身就是这么分工的。
- 2.85（186）：去掉 `setState` 里 `flags = 0` 的强推，以及 `updateStateForFlag` 的逐次打点。
  那一版把「永远不收起」硬塞进状态机，虽然能让任务栏常显，但把输入法/沉浸的让位逻辑一起废掉了。
- 2.84（185）：删掉 2.83 的临时诊断，改成在 `TaskbarActivityContext` 构造后打一行
  `currentTaskbarLayout=0x7f0d02c2 (常驻) isTransientTaskbarLayout=false`，
  用来一眼看出桌面到底选了 `taskbar_override`（`0x7f0d02c2`）还是 `transient_taskbar_override`（`0x7f0d02dc`）。
- 2.83（184）：修 `transientMode()` 的读取时序。第一次 `isTaskbarTransientState` 是在
  `TaskbarSettingsConfig` 构造函数里被问的，那时 `ActivityThread.currentApplication()` 还没就绪，
  读不到模块设置就会落回 ROM 值；改成直接抓 `this.mContext`，并把「读失败」的不缓存 500ms 节流。
  同时挂上 `DisplayController.isTransientTaskbar` 的诊断日志（原值 / navMode / 覆盖后结果）。
- 2.82（183）：常驻模式改回**系统原生 persistent 布局**，即 `isTaskbarTransientState` 返回 `false`。
  这一版暴露出「手势导航下 persistent 布局不画」的问题（见 2.86 的修复）。
- 2.81（182）：在 `StatePropertyHolder.setState` 入口把 `flags` 换成 `0`，让收起条件永不成立。
  任务栏确实常显了，但仍是悬浮布局的圆角胶囊，且输入法/沉浸不再让位——方向不对，2.85 撤掉。
- 2.80（181）：修「写 System、读 Secure」的 namespace 错位。ROM 设置页把
  `enable_launcher_tools_transient_entry` 写进 `Settings.System`，桌面却用 `Settings.Secure` 读，
  外加 System 写入被 SettingsProvider 拦掉，三者叠加导致怎么切都没反应。
  这一版直接替换 `SettingsCache.getValue`，从 `Settings.System` 取值。
- 2.79（180）：**适配桌面 17.5.5**。
  - **`ScreenUtils` 的混淆名又变了**：17.5.4 是 `wn9`，17.5.5 是 **`bo9`**（方法仍是 `j()`）。
    依据：`OplusHotseat.updateDockerBgIfNecessary` 的第一条指令就是 `invoke-static {}, Lbo9;.j:()Z`，
    和旧版 `if (ScreenUtils.isFoldScreenExpanded()) {...}` 同构。17.5.5 里 `wn9` 与 `bo9` 两个类都在，
    所以候选名单里两个都留（`"com.android.common.util.ScreenUtils", "wn9", "bo9"`）。
  - **尺寸改成接管桌面自己的取值入口** `com.android.launcher3.ResourceUtils.getDimensionPx(Context,int,int)`。
    17.5.x 的调用链是 `TaskbarUtils.getTaskbarHeightPx()` → `ResourceUtils.getDimensionPx(ctx, id, dpi)`，
    它内部虽然也调 `Resources.getDimensionPixelSize`，但随后会按 `mOriginDensityDpi` 再缩放一次；
    直接在这个入口返回 `dp × density` 更准，也不依赖全局 `Resources` hook（后者仍然保留作兜底）。
  - **新增「size 生效」日志**：三种尺寸各打一条
    `size 生效: 高度 60dp -> 158px (ResourceUtils.getDimensionPx)`，用来确认 hook 到底有没有命中；
    以前只有 `dimen ids resolved`，只能说明「解析到了 ID」，不能说明「真的改写了」。
  - `hooked taskbar size` 这行不再打印 `overrides(h/i/t)=false/false/false`——那一刻配置还没读
    （第一次 `getDimension*` 才懒加载），三个 false 会让人误判成「没开启自定义」。
  - 配置里 blur / 圆角存着开启、但根开关「手机强制开任务栏」是关的时候，明确打一条
    `模糊/圆角已保存为开启，但根开关…没开 —— 按设计不生效`。
- 2.78（179）：**加载时打版本横幅**。注入桌面先打
  `===== v2.78 (179) 注入 com.android.launcher =====`，收尾再打
  `装载结果 v2.78 (179): config=ok settings=skip size=ok phone=ok handle=ok dock=ok icon=ok`。
  起因：2.76 与 2.77 在 17.5.4 上的失败日志文本**完全一样**，光看 `hookSize failed: ...ClassNotFoundException`
  分不清手机里跑的是哪一版（11-11 那份日志就是这样，实际跑的还是 2.76）。
  以后日志里搜 `v2.78`，没有这行就说明 APK 根本没换成新版。
  - 顺带把 7 个 hook 各自的 try/catch 收成一个 `runHook()`，失败只记一行、不影响后续步骤；
    每步的成功/跳过进入最后的汇总行。
  - 源码包补齐 `gradlew` / `gradlew.bat` / `gradle/wrapper/gradle-wrapper.jar`（此前缺这几个文件，
    解压后无法在命令行构建，只能靠 Android Studio 自动补）。
- 2.77（178）：**适配桌面 17.5.4**。17.5.4 把一批类和资源类改名/混淆，2.76 在上面有 4 个 hook 组
  直接抛 `ClassNotFoundException`，只剩「解除悬浮限制」和「隐藏手势条」生效。
  - **`com.android.launcher3.R$dimen` 整个类消失**（R8 把 R 类内联了）→ 尺寸 hook 改成运行时
    `Resources.getIdentifier(name, "dimen", "com.android.launcher")` 反查 ID。懒解析 + 500ms 节流：
    `getDimension*` 是全局 hook，先拿到的 Resources 不一定是桌面的，取不到要换一个再试，
    但不能每帧都 `getIdentifier`。三个资源名（`oplus_taskbar_height_normal` /
    `oplus_taskbar_icon_size` / `oplus_taskbar_icon_touch_size_height`）在 17.5.4 里都还在。
  - **`com.android.common.util.ScreenUtils` → `wn9`**（类里还留着 `"ScreenUtils"` 字符串常量），
    `isFoldScreenExpanded()` → **`j()`**。依据：`OplusHotseat.updateDockerBgIfNecessary` 里
    `wn9.j` 正好紧挨在 `setDockerBackground` 之前，和旧版 `if (isFoldScreenExpanded()) {...}` 同构。
  - **`AppFeatureUtils` / `FeatureOption` 整包被裁掉** → 改成可选（找不到只记一条 skip 日志，
    不再让整组 hook 挂掉）。`TaskbarProfile$Companion.isSmallScreenForTaskbar` 与
    `DeviceProfileExtOplusImpl.isTaskbarPresent` 都还在，手机强制开任务栏靠这两个。
    顺带给 `isTaskbarPresent` 的替换逻辑补了 try/catch —— `XC_MethodReplacement` 抛出的异常
    会直接传进桌面进程，必须自己兜底。
  - **`LauncherTaskbarSettingFragment` 没了**（改成了 `LauncherTaskbarSettingActivity` + 混淆 fragment，
    原来的 `mTaskbarTransientSwitch` 字段也不存在）→ 这块**暂时放弃**，改成可选、不再报错。
    只影响「Pad 设置页里那个『任务栏显示方式』菜单是否自动出现」，不影响任何实际功能。
  - 新增 `findFirstClass` / `findOptional` / `hookFirstMethod` 三个跨版本工具，以后适配新版本
    只需往候选列表里加名字，不用改结构。
- 2.76（177）：**暗色桌面图标**——新增 `drawable-night/ic_launcher_background.xml`，
  中性灰垂直渐变 `#343434 → #0C0C0C`；`drawable-night/ic_launcher_foreground.xml` 几何不变、底板 45% → 55%。
  **换算要点**：自适应图标只有中间 72dp 可见（108 的 66.7%），想让人看到 44→20 的渐变，
  整张 108 就得铺 34→12，否则可见区只剩一半的色差、看着发平。
- 2.75（176）：**图标前景缩小**——`scale 2.6 → 2.0`、`translate 22.8 → 30`。
  2.74 的图形高 52（占 72dp 可见区 72%），两根细轨几乎贴边；现在 40（55.5%），上下各留 16 单位。
  换算：**占可见区比例 = 20 × scale / 72**。
- 2.74（175）：**换桌面图标**——蓝色对角渐变底 + 新图形（上下两根细轨夹一块半透明底板）。
  - 底：`#4FA3FF → #1746C8`，左上到右下；原来那层 `#1AFFFFFF` 左上高光去掉了，
    在纯蓝上会显出一条硬边，不如纯渐变干净。
  - 图形：取自用户给的 24 网格 SVG（`slider-vertical-svgrepo-com.svg`），
    `scale 2.6 + translate 22.8`（= 108/2 − 12×2.6）居中放大到 108 画布，图形本身 12,12 为中心。
  - 上色：两根细轨 100% 白（主形），中间底板 45% 白（辅助形）—— 原 SVG 是底板 0.4 + 细轨实心，
    这里按本项目图标规范「主形 100% + 辅助形 45%」保持同样的主次关系，只把底板从 0.4 提到 0.45
    好在蓝底上不至于糊成一片。
  - `ic_launcher_monochrome.xml` 同步换成同一图形（主题化图标不会退回旧胶囊）。
- 2.73（174）：**修复 Dock 圆角在桌面 17.3.12 上不生效**（两个 17.3.12 变体都验证过）。
  - 根因：17.3.12 把底栏背景 drawable 换成了 `LayerBlurDrawable`（17.3.11 是 `RenderEffectDrawable`），
    它**没有 `mBlurNode` 字段**，于是 `applyDockRadius` 落到兜底路径，
    只调了 `OplusBlurProperties.setBlurCornerRadius(F,Z,ItemInfo,Z)`。
    反汇编该方法的实现：
    ```
    iget-object  OplusBlurProperties->mLayerBlurDrawable : LayerBlurDrawable
    if-eqz       -> 7                       // 为 null 就静默跳过
    invoke-virtual LayerBlurDrawable->setCornerRadius
    ```
    也就是说 **`mLayerBlurDrawable` 为 null 时它什么都不做，也不抛异常**
    —— 所以日志里既没有效果，也没有 `set failed`。
  - 17.3.12 真正的圆角入口在 drawable 自己身上：
    `LayerBlurDrawable.setCornerRadius(float radius, boolean isFolder, ItemInfo)`，
    内部会更新 `mBlurDrawable`（`un.d`）和 `mDefaultDrawable`（`GradientDrawableWrapper`）两层，
    再 `refreshBlurDrawableParam()`。
  - 修法：**优先直接对 `mDockerBackgroundDrawable` 调 `setCornerRadius`**，
    老版本没有这个方法时才退回 `prop.setBlurCornerRadius`；
    新增 `callIfPresent()` 判断「到底有没有真的调到」（`callLoose` 对 void 方法永远返回 null，
    分不清成功与没找到）。
  - 顺带修掉一个「圆角时好时坏」的隐患：原来只用 `px == 上次值` 做守卫，
    桌面重建 `LayerBlurDrawable` 后新实例拿不到圆角。现在用**弱引用记录上次设过圆角的 drawable 实例**，
    实例变了就重设；并且每次检查 `mRadius`，被桌面重置时也重写回去。
  - 日志增加 `via=drawable.setCornerRadius` / `via=prop.setBlurCornerRadius` / `via=none`，
    一眼看出走的是哪条路。
- 2.72（173）：**尺寸 hook 在「默认值」时不再介入**（针对 17.3.12 桌面 ANR 的排查与加固）。
  - 现象（OnePlus PYB110 / 桌面 17.3.12）：开启模块后桌面被系统杀掉重启（表现为闪退）。
    日志里不是 Java 崩溃，而是 **ANR**：
    `Reason: Input dispatching timed out (Taskbar is not responding ...)`，
    随后 `Killing ... user request after error` → 桌面进程重启。
  - ANR 时主线程卡在 `HardwareRenderer.syncAndDrawFrame` 等渲染线程，
    渲染线程卡在 `dequeueBuffer` 等缓冲区释放 → 属于**渲染管线停顿**，不是异常。
  - 顺手修掉一个真实隐患：`hookSize` 原来只要「启用尺寸自定义」就无条件覆盖
    `oplus_taskbar_height_normal` / `icon_size` / `icon_touch_size_height` 三个 dimen，
    即使配置值就是默认的 44/26/42。这三个值是按 **17.3.11** 反汇编出来的，
    换版本后如果原版值变了，模块会把尺寸强行拉回旧值，和 ROM 自己的 DeviceProfile 不一致。
    现在：**配置值 == 默认值时不替换**，完全交给系统资源。
  - 安装日志增加 `overrides(h/i/t)=false/false/false`，一眼看出尺寸是否真的被接管。
  - 注意：已核实 17.3.12 的原版值仍是 44/26/42（无配置变体），
    所以这条**不是**本次 ANR 的根因，属于预防性加固；ANR 的嫌疑集中在
    「手机强制开启任务栏」这条实验性路径上（见 README 第十节）。
- 2.71（172）：隐藏桌面图标后**自动刷新桌面**（之前图标不跟随开关）。
  - 现象：`setComponentEnabledSetting` 改了 alias 后，系统确实发了 PACKAGE_CHANGED，
    但 ColorOS 桌面不跟着刷新，图标既不消失也不回来；
  - 做法：设置页改完组件状态后把 `Cfg.K_ICON_REFRESH`（`padtaskbar_icon_refresh`）这个**令牌 +1**，
    桌面进程在 `Launcher.onResume` 里比对令牌，变了就调 **`LauncherModel.forceReload()`**；
  - 全程在桌面进程内完成 —— **不用 root、不杀桌面进程**（比 `am force-stop` 温和），
    时机正好是「用户从设置页回到桌面」那一刻；
  - 继承链已确认：`Launcher.onResume` ← `BaseQuickstepLauncher.onResume`（第 0 条指令就 `invoke-super`）
    ← `QuickstepLauncher` 不重写，所以挂基类能覆盖整条链；
  - 进程内第一次 `onResume` 只记录令牌不重载（刚启动本来就是最新状态），之后才比对；
  - 令牌读写放后台线程（`put()` 可能走 root，阻塞主线程会卡顿）。
- 2.70（171）：**隐藏桌面图标改实现** —— 从「hook 桌面图标绘制」改成「隐藏本应用自己的桌面图标」。
  - 2.69 的做法（hook `BubbleTextView.onDraw` 让桌面上的图标不画）**已整体移除**，
    连带 `Cfg.K_HIDE_ICONS`、`MainHook` 里的 `hideIcons()` / `underWorkspace()` 全部删掉；
  - 新做法：桌面图标从 `MainActivity` 挪到 **`activity-alias`（`.LauncherAlias`）** 上，
    开关直接 `PackageManager.setComponentEnabledSetting(DISABLED/ENABLED, DONT_KILL_APP)`，
    **点一下立即生效**，不走 Settings、不需要「保存」；
  - 为什么不用文章里「intent-filter 加 `<data>`」的写法：那个是**安装期静态**的，做不了运行时开关；
    `activity-alias` 是同一效果的运行时版本；
  - `MainActivity` 保留两条入口，隐藏图标后仍能进来：
    ① `de.robv.android.xposed.category.MODULE_SETTINGS`（LSPosed 模块列表 → 打开）
    ② `padtaskbar://open` 深链接（`adb shell am start -a android.intent.action.VIEW -d "padtaskbar://open"`）；
  - `DONT_KILL_APP` 必须带，否则系统会杀掉本进程、设置页当场闪退；
  - 状态以 `getComponentEnabledSetting` 为准（DEFAULT / ENABLED = 可见，三种 DISABLED = 隐藏），
    每次进设置页重新读，不存 Settings；
  - 新增 Toast：`toast_icons_hidden` / `toast_icons_shown` / `toast_icons_failed`（四套语言）。
- 2.69（170）：新增**隐藏桌面图标**（其他页 → 其他功能卡片，两套主题都有）。
  - 实现：hook `com.android.launcher3.BubbleTextView.onDraw`，命中时直接不画。
    桌面上的图标和文件夹图标都是 BubbleTextView；ColorOS 实际实例化的 `OplusBubbleTextView`
    重写 onDraw 后 `invoke-super` 回基类，`DoubleShadowBubbleTextView` 同理，所以挂基类就能全覆盖；
  - 只拦**挂在 `Workspace` 下**的图标（沿 parent 链按类名找，最多 10 层），
    所以 Dock 栏（`OplusHotseat`）和抽屉里的图标照常显示；
  - 视图仍在、布局与点击逻辑不受影响，只是看不见 —— 图标位置仍可点击；
  - 小部件不隐藏（只处理 BubbleTextView），所以「图标没了、时钟还在」；
  - 配置键 `padtaskbar_hide_icons`，**300ms 节流重读**（`hideIcons()`），
    改完回到桌面刷新一下就生效，**不需要强制重启桌面**；
  - 新增 `Cfg.K_HIDE_ICONS`、`UiState.hideIcons`、四套语言 `hide_icons_title/summary`。
- 2.68（169）：`保存并重启系统桌面` / `强制停止系统桌面` **执行成功后弹 Toast**。
  - 之前两者成功都走 `ui.message`（页面底部 Snackbar）。但 `am force-stop` 一旦成功，
    系统桌面立刻被重启、设置页退到后台，**Snackbar 根本来不及被看到** —— 所以这两条成功路径改成系统 Toast
    （Toast 是系统窗口，能盖在桌面上面）。
  - 失败路径仍然用 Snackbar：`toast_saved_no_root` / `toast_no_root` 会配合
    `openLauncherAppInfo()` 跳到桌面应用信息页，Snackbar 在自家界面里更合适。
  - 新增 `MainActivity.toast(res)` 辅助方法（必须在主线程，调用点都在 `runOnUiThread` 内）。
  - `保存`（不重启）、`重置`、`保存失败` 三条未改动，仍是 Snackbar。
- 2.67（168）：**md3e 页面同步外观卡的改动**（2.59/2.60 只改了 PUI）。
  - `ExpressiveUi.kt` 的「圆角」`SectionCard` 换成**外观卡**（标题 `section_appearance`），
    内含 `手机强制开启任务栏 → Dock 模糊背景 → Dock 圆角开关 → 圆角滑块`；
  - 从「其他」页移除 `force_title` / `blur_title` 两张独立 `SwitchCard`，只剩 `隐藏手势指示条` / `Dock 光效`；
  - 新增卡内行组件 `ExpSwitchRow`（图标 + 标题 + 可选副标题 + 开关），`enabled=false` 时图标/文字
    alpha 0.45、`Switch` 走系统禁用态；`RowIcon` 增加 `alpha` 参数；
  - `enabled` 与 PUI 完全一致：模糊 `forcePhone`、圆角开关 `forcePhone && blur`、滑块 `forcePhone && blur && radiusOn`；
  - md3e 的圆角滑块原来只挂 `radiusOn`，现在多叠了两层门控（与 PUI 对齐）；
  - `radius_card_title`（「圆角」）自此无引用，保留资源不删。
- 2.66（167）：操作卡里的**三个按钮改成 16dp**（12dp → 16dp）。
  - `Button`（保存并重启）、`FilledTonalButton`（保存）、`PuiGhostButton`（重置 / 强制停止）；
  - 50dp / 46dp 高配 16dp 圆角仍是圆角矩形（半高 25 / 23），不会变成胶囊；
  - 卡片圆角保持 20dp（2.65 的状态）；状态卡的「授权」小按钮仍是 12dp，未动。
- 2.65（166）：**圆角全部撤回 2.63 的取值**（撤销 2.64）。
  - `PuiShapes.large`：24dp → **20dp**（功能卡片 / 操作卡 / 状态卡 / 顶部提示卡一起回来）；
  - 操作卡按钮：`Button` / `FilledTonalButton` / `PuiGhostButton` 24dp → **12dp**；
  - 状态卡「授权」按钮本来就是 12dp，未受影响。
- 2.64（165）：PUI 主题的**卡片圆角 20dp → 24dp**，操作卡内的按钮同步到 24dp。
  - `PuiShapes.large` 改成 24dp —— `shapes.large` 在 PUI 只被两处用：
    顶部提示卡（`PuiUi.kt:297/303`）和 `PuiGroup` 的卡片（`:518/525`），
    所以功能卡片、操作卡、状态卡、提示卡一次全改到；
  - 操作卡里的 `Button` / `FilledTonalButton` 从 12dp 改 24dp，`PuiGhostButton`（重置 / 强制停止）同样；
  - 状态卡里的「授权」小按钮仍是 12dp（不在「操作」卡内，未动）。
  - 注意：按钮高度 50dp / 46dp，24dp 圆角已接近半高，视觉上基本是胶囊。
- 2.63（164）：主页固定标题**与卡片标题左对齐**，并**下移 4dp**。
  - 左边距 `20dp → 28dp`：28 = 页面内容的 16dp（`PuiPageSize` 的 Column padding）+ 12dp
    （`PuiGroup` 标题的 padding），改完两个标题左边缘严格对齐；
  - 上边距 `statusBarDp + 6dp → statusBarDp + 10dp`。
- 2.62（163）：**应用改名** `app_name`：`Pad 任务栏` → **`任务栏客制化`**。
  - 桌面图标名、LSPosed 模块列表名都读 `@string/app_name`（manifest 的 `android:label`），改一处全生效；
  - 四套语言：en `Taskbar Customization`、zh `任务栏客制化`、zh-rTW / zh-rHK `任務欄客製化`；
  - `module_description` 没动 —— 那里的「Pad 任务栏」指的是**系统桌面自己的 Pad 任务栏特性**，
    不是应用名，读起来仍然成立。
- 2.61（162）：两处文案调整。
  - 主页标题 `page_size`：`尺寸与圆角` → **`任务栏客制化`**；
  - 悬浮栏第一个 tab `tab_size`：`尺寸` → **`主页`**；
  - 四套语言同步（en：`Taskbar customization` / `Home`；zh-rTW / zh-rHK：`任務欄客製化` / `主頁`）；
  - 只改字符串资源，逻辑零改动；已用 `aapt2 dump strings` 校验进包。
- 2.60（161）：hook 侧把「Dock 模糊」「Dock 圆角」也挂到 `forcePhone` 上，**和 2.59 的 UI 置灰对齐**。
  - `ensureLoaded()` 里：`sBlur = forcePhone && blurRaw`、`sRadiusDockOn = forcePhone && radiusRaw`；
    原来只要设置项为 1 就生效，导致「界面灰了但效果还在跑」；
  - 原始设置值仍完整保留（`blurRaw` / `radiusRaw` 只用于日志），根开关重新打开后原样恢复，不会被清掉；
  - 日志加了 `blur=true(raw false)` / `radiusDock=original(raw true)` 这种对照，排查时能看出是「被门控」还是「本来就没开」。
  - 因为配置只在 `ensureLoaded()` 里读一次（`sLoaded` 一次性），改完仍需**强制重启桌面**才生效，与文案一致。
- 2.59（160）：把「手机强制开启任务栏」挪进**尺寸页的外观卡片**，并作为模糊 / 圆角的**根开关**。
  - 外观卡新顺序：`手机强制开启任务栏` → `桌面 Dock 栏模糊背景` → `Dock 栏圆角` → 圆角滑块；
  - `enabled` 逐层叠加：
    模糊 `= ui.forcePhone`、圆角开关 `= ui.forcePhone && ui.blur`、
    圆角滑块 `= ui.forcePhone && ui.blur && ui.radiusOn`；
  - 「其他功能」卡片剩 `隐藏手势指示条` / `Dock 光效` 两行；
  - 仍然只联动 UI、不改状态（关掉根开关不会清掉子项的值）。
- 2.58（159）：「Dock 模糊背景」的说明文案**精简**。
  - 旧：`实验性：给桌面 Dock 栏（首页底部那条图标栏）加上和 Pad 一样的毛玻璃背景。走系统桌面自己的模糊流程，不可用时保持原版样子。需要重启系统桌面生效。`
  - 新：`实验性：给桌面 Dock 栏加上模糊背景。开启或者关闭后需要强制重启桌面。`
  - 四套语言同步（en / zh / zh-rTW / zh-rHK），`values/strings.xml` 的英文也改成对应的短句；
  - 只改字符串资源，逻辑零改动；已用 `aapt2 dump strings` 校验打包进 APK 的确实是新文案。
- 2.57（158）：外观卡**行序调整**为「Dock 模糊背景 → Dock 圆角开关 → 圆角滑块」，
  让父级排在子级前面（2.54~2.56 时模糊一直在最后一行，读起来是「子项管着父项」）。
  - 只换了三行的顺序和 `showDivider`（true / true / false），`enabled` 条件一字未改；
  - 2.56 的联动关系保持不变：圆角开关 `enabled = ui.blur`、滑块 `enabled = ui.blur && ui.radiusOn`。
- 2.56（157）：外观卡的**联动方向反过来**（2.55 做反了）：以「Dock 模糊背景」为父级，
  关掉模糊后**圆角开关 + 圆角滑块**置灰。
  - 圆角开关：`enabled = ui.blur`；
  - 圆角滑块：`enabled = ui.blur && ui.radiusOn`（两个条件都要满足才可拖）；
  - 模糊开关本身恢复为始终可点（去掉 `enabled = ui.radiusOn`）；
  - 同样只联动 UI，不改状态：关掉模糊不会把 `ui.radiusOn` 置 false，重新打开模糊后原值自动回来。
- 2.55（156）：`PuiSwitchRow` 新增 `enabled` 参数，「Dock 模糊背景」在 **Dock 圆角关闭时置灰**。
  - `PuiSwitch` 本来就有 `enabled`（禁用时轨道变 `surfaceVariant@60%`、`clickable(enabled=false)`、
    不触发触感），这次只是把参数透传到行组件；
  - 置灰时行内图标 / 标题 / 副标题统一降到 `alpha 0.45`（`PuiRowIcon` 增加 `modifier` 参数以支持）；
  - **只是 UI 联动，不动状态**：关掉圆角不会把 `ui.blur` 改成 false，重新开启圆角后原值自动回来。
  - 注意：hook 侧「Dock 模糊」和「Dock 圆角」其实是两条独立逻辑（前者换背景 drawable、后者裁切轮廓），
    所以这是纯界面上的从属表达，不影响实际功能。
- 2.54（155）：把「桌面 Dock 栏模糊背景」开关从**其他功能卡片**挪到**尺寸页的外观卡片**。
  - 外观卡：`Dock 圆角`（开关）→ 圆角滑块 → `Dock 模糊背景`（开关），分隔线 true/true/false；
  - 功能卡只剩 `强制任务栏` / `隐藏手势指示条` / `Dock 光效`；
  - 只动了 `PuiUi.kt` 里两处 `PuiGroup` 的行顺序和 `showDivider`，控件与状态完全复用（`ui.blur`），
    逻辑零改动；md3e 页面未动。
- 2.53（154）：**NavBar 回退到 2.49 的状态**（用户要求）。
  - 还原 `GLASS_FILL_LIGHT/DARK`：`0x99`（60%）→ **`0xB3`（70%）**；
  - 还原 `rememberNavBackdrop` 的默认半径：`64dp` → **`24dp`**；
  - 相关注释一并还原。**2.49 的模糊架构（pager 图层自带 RenderEffect + 胶囊蒙版）保持不变** ——
    回退的只是填色透明度和模糊半径这两个参数；
  - 已用 `diff -rq` 核对：`PuiFloatingNavBar.kt` / `PuiUi.kt` 与 2.49 的源码**完全一致**，
    其余文件未受影响；版本号仍按约定递增到 2.53（154），不回退版本号以免安装时降级。
- 2.52（153）：NavBar 模糊半径 `40dp → 64dp`（`rememberNavBackdrop` 默认值）。
  - 单位换算确认无误：`rememberNavBackdrop` 里 `blurRadius.toPx()` 后直接喂给
    `createBlurEffect`，3.5x 屏上 40dp ≈ 140px 半径、64dp ≈ 224px；
  - 再往上加收益递减（大半径会把背后内容糊成一片纯色，反而看不出「在模糊」），
    想更「像玻璃」应该调低 `GLASS_FILL_*` 的 alpha 而不是继续加半径。
- 2.51（152）：PUI 悬浮栏**填色更透明**：`0xB3`（70%）→ **`0x99`（60%）**，亮 `#99FFFFFF` / 暗 `#99000000`，
  模糊透出比例从 30% 提到 40%。
  - 只改 `GLASS_FILL_LIGHT/DARK` 两个常量；注释同步了 4 处（文件头、常量 KDoc、绘制处、`PuiUi` 的 `useNavBlur` 说明）；
  - 再往下的档位：`0x80`（50%，玻璃感更强）、`0x66`（40%，接近纯玻璃但标签可能不够清楚）。
- 2.50（151）：NavBar 模糊半径 `rememberNavBackdrop(blurRadius)` 默认值 `24dp → 40dp`。
  - 只改默认值（调用点仍是 `rememberNavBackdrop()`），改一处就全局生效；
  - 同步更新 `PuiFloatingNavBar.kt` 的 `backdrop` 参数说明、`PuiUi.kt` 里 `useNavBlur` 处的注释；
  - 注意代价：模糊半径翻倍，整层 pager 每帧的高斯采样范围也随之变大，拖动 / 弹跳期间更吃性能。
- 2.49（150）：**换一种实现 NavBar 模糊**（2.48 的「快照图层」方案在设备上画不出来，截图里栏后文字依然清晰）。
  - 不再录页面快照；pager 那一层的 RenderEffect 改成：系统原生 `createBlurEffect`（24dp）× 胶囊形 alpha 蒙版，叠在原有顶部渐变模糊之上。
  - 蒙版是 `BitmapShader` + 每帧更新的 `Matrix`，跟着 NavBar 的位置 / 拉伸 / 压扁走；只有 NavBar 后面那一块是糊的。
  - 玻璃填色保持 `#B3FFFFFF` / `#B3000000`，模糊从下面透出来。
- 2.48（149）：PUI 悬浮栏**模糊显形**。原生 `RenderEffect` 高斯模糊（`BlurEffect`，半径 24dp）一直在渲染，
  但 2.47 的填色 alpha 是 `0xF0`（94%）把它几乎完全盖住；填色改成 `#B3FFFFFF`（亮）/ `#B3000000`（暗），约 30% 透出模糊。
  - 只改了两个颜色常量 `GLASS_FILL_LIGHT/DARK`；模糊半径仍在 `rememberNavBackdrop(blurRadius)`，想更糊/更清晰调 alpha 或半径即可。
- 2.47（148）：PUI 悬浮栏的**填色**改成 `#F0FFFFFF`（亮）/ `#F0000000`（暗）。
  - `0xF0 = 240/255 ≈ 94%`，剩下约 6% 让下面那层模糊透出来（很淡，只在色块交界处隐约可见）；
  - 模糊层本来就在渲染（`useNavBlur = true`），这次不用改开关；
  - 顶部高光、描边、底部投影都不受影响。
- 2.46（147）：底部阴影**整体透明 50%**。每层 alpha 减半：`0.055 → 0.0275`（亮）、
  `0.065 → 0.0325`（暗）。
  注意 alpha 合成不是线性的 —— 每层减半后，4 层叠加的实际浓度是原来的约 52%
  （0.20 → 0.11 / 0.24 → 0.12），也就是「比原来透明约 50%」，符合要求。
- 2.45（145→146）：底部阴影**缩小范围 + 加柔化**。
  - 总下沉量 `4dp → 3dp`（`BOTTOM_SHADOW_HEIGHT`），沿圆角绕上去的部分明显变短；
  - 柔化用两个纯绘制手段，不引入 `RenderEffect`（本工程的图层模糊一直不稳，见 2.09~2.13）：
    ① **多层叠加**：`BOTTOM_SHADOW_LAYERS = 4` 层同形状逐层下沉（0.75/1.5/2.25/3dp），
       每层低透明度，靠近栏体处被覆盖最多次、最浓，往外递减 —— 模拟高斯发散；
    ② **两端淡出**：每层再套一道横向渐变，左右各 `BOTTOM_SHADOW_EDGE_FADE = 14%` 淡到透明。
       没有这一道的话，胶囊圆角会把阴影「带」到左右两侧，看起来像描边（2.44 就是这个毛病）。
  - 每层透明度 `0.055`（亮）/ `0.065`（暗），4 层叠加后靠近栏体约 `0.21 / 0.22`。
  - 参数都抽成常量放在 `PuiFloatingNavBar.kt` 顶部，改一个数就能调。
- 2.44（145）：PUI 悬浮栏的阴影改成**只在底部 4dp**（亮色淡灰 / 暗色淡白），上 / 左 / 右都不加。
  - 原来的 `Modifier.shadow(8.dp)` 是**四周均匀**的黑色投影，做不到单向，已移除；
  - 新做法：把同一个胶囊**向下平移 4dp** 画在背后（`.drawBehind`），被栏体盖住后露出的
    那一圈月牙就是「只有底部的阴影」。位置在 `.clip(shape)` **之前**，否则往下多出的 4dp 会被切平；
  - 颜色：`BOTTOM_SHADOW_LIGHT = Black @ 10%`（叠在浅色页面上即淡灰）、
    `BOTTOM_SHADOW_DARK = White @ 12%`（叠在深色页面上即淡白）；
  - 因为是「同形状下沉」，阴影会沿底部两个圆角贴合着走一段，这是真实底部投影的形态；
    顶部确实一点都没有。
- 2.43（144）：**md3e 页面的主题切换也加上触感**。2.39 只加在 PUI 的 `PuiThemeRow` 上，
  而 md3e 用的是另一套 `ExpressiveUi.kt` 的 `ThemeOption`（两张卡片），点它没有反馈。
  - 同样用 `ContextClick`，同样 `if (!selected)` 才震（点已选中的卡不会触发展开动画）；
  - 现在两套页面的四个主题入口（md3e 页 2 个 + PUI 页 2 个）行为一致。
- 2.42（143）：**修「某台设备完全没有触感」**——刻度类触感从 `SegmentFrequentTick` 换成 `CLOCK_TICK`。
  - 日志（OPPO PMX110 / Android 17）里的铁证：
    ```
    effect=Prebaked{effect=TEXTURE_TICK, strength=MEDIUM, fallback=true}
    reason=performHapticFeedback(constant=27)
    ```
    `SEGMENT_TICK=26`、`SEGMENT_FREQUENT_TICK=27`，所以 27 就是我们发的滑块 / 滚动刻度。
    请求**已送达 VibratorManagerService**（说明权限、系统「触感反馈」开关都没问题），
    但厂商没有为这个 API 34 常量做波形映射，`fallback=true` 退到了通用的 `TEXTURE_TICK`，
    振幅极低，高频连续触发时手基本感觉不到。
  - 改用 `HapticFeedbackConstants.CLOCK_TICK(4)`：API 3 就有的老常量，AOSP 的
    `NumberPicker` / `TimePicker` 一直用它，各家 OEM 都有真实映射，语义也一致（一次「哒」）。
  - 封装成 `PuiHaptics.kt` 的 `rememberTickHaptic()`，滑块与滚动边界共用；
    删掉 `SLIDER_HAPTIC` / `EDGE_HAPTIC` 两个常量。
  - 仍走 `performHapticFeedback`，所以照样受系统总开关约束，**不需要 VIBRATE 权限**。
- 2.41（142）：滑块刻度步长 `SLIDER_HAPTIC_STEP` 由 2 改成 **3**（约 13.5dp 行程一次，
  中速拖动约 22 次/秒）。只改常量和注释，判据仍是「显示值 ÷ 步长」的整数商。
- 2.40（141）：滑块刻度从每 1 个单位改成**每 2 个单位**震一次（约 9dp 行程一次，中速拖动约 33 次/秒）。
  - 新增 `SLIDER_HAPTIC_STEP = 2`，判据改成「显示值 ÷ 步长」的**整数商**（bucket）：
    直接比浮点差 2.0 会在 43.9→46.1 漏震、46.1→46.3 又重复震；
    用整数商后震动和界面上的 dp 数字严格对齐（20→22→24…）；
  - 振幅仍用 `SegmentFrequentTick`（低振幅档），要更实的点击感换回 `SegmentTick`；
  - 状态变量 `lastHapticValue` → `lastHapticBucket`。
- 2.39（140）：**点主题行切换时加触感**（`PuiThemeRow`，PUI / Material 3 Expressive 两行都生效）。
  - 用 `HapticFeedbackType.ContextClick`：一次干脆的「选中」点击，比开关的 `ToggleOn` 更贴单选语义；
  - **只在真的换主题时震**：点已选中的那行不会触发展开动画（`PadTaskbarApp` 里
    `if (ui.theme == shown) return@LaunchedEffect`），震一下反而莫名其妙，所以加了 `if (!selected)`。
- 2.38（139）：**滑块刻度从每 5 个单位改成每 1 个单位震一次**。
  - 判据从「浮点差 ≥ 5」改成**比较取整后的值**（`mutableIntStateOf`）：
    界面显示的是 `roundToInt` 后的 dp 数，用浮点阈值会在 `43.2→44.3` 这种跨整点处漏震或连震两次，
    改成比整数后震动和显示数字严格同步；
  - 密度提高 5 倍后（≈4.5dp 行程一个单位，中速拖动约 60 次/秒），正常振幅会连成马达嗡鸣，
    所以把振幅降到 `SegmentFrequentTick`（AOSP 定义就是「用于高频事件的低振幅刻度」）；
    触感类型抽成 `PuiComponents.kt` 顶部的 `SLIDER_HAPTIC`，想要更实的点击感就换回 `SegmentTick`；
  - 顺带清掉失去使用方的 `mutableFloatStateOf` / `kotlin.math.abs` import。
- 2.37（138）：**滑到顶 / 底的触感调轻**。原来用 `GestureThresholdActivate`（系统里偏重的一档，
  手感接近「长按到位」的双击顿感），滑到底时太冲；改成 `SegmentFrequentTick` ——
  `SegmentTick` 的低振幅版本，同为「刻度」手感但明显更轻。
  触感类型抽成 `PuiUi.kt` 顶部的 `EDGE_HAPTIC` 常量，方便再调：
  更轻用 `TextHandleMove`，更明显用 `SegmentTick` / `ContextClick`。
  触发时机没变（只在**进入**贴边状态时震一次，`drop(1)` 跳过初始状态）。
- 2.36（137）：**「隐藏手势指示条」图标换成 `check.svg`**（两块圆角方块 + 中间通高竖条）。
  - 枚举 `PuiIcon.GestureBar` → `PuiIcon.Split`（原来的横条 + 斜杠造型已不用，`rotate` import 一并删掉）；
  - 关键点：左右两块只有**朝外那一侧**是 r4 圆角，内侧（x12 / x15）是直角，
    所以用逐角半径的 `RoundRect`（`topLeft`/`bottomLeft` 只给一侧），不能用统一圆角的 `rr()`；
  - 坐标（÷24）：中竖条 `14.25–15.75 / 2–22` r0.75、左块 `2–12 / 4–20`（左两角 r4）、
    右块 `15–22 / 4–20`（右两角 r4）、左块内短竖条 `6.25–7.75 / 7.75–16.25` r0.75；
  - 同样用 SVG 解析器做基准比对，96px / 240px 差异 <0.5% 且全部落在边缘抗锯齿，
    24px 档也能读出「两块 + 中缝」的结构。
- 2.35（136）：**重画 `brush-2` 图标**——2.34 用「尖角梯形 + 两个圆角矩形」近似，丢了桶身两肩的圆弧
  和提手的半圆底，24dp 下看着像个方箱。这次直接按 SVG 的四条路径逐点还原（原始坐标 ÷24）：
  - 桶身（浅色）：顶边 `6.81–17.19 @ y2`、底边 `4.5–19.5 @ y14`，两肩各一段 `cubicTo`
    （左 `(3.65,3.53) (5.04,2)`、右 `(18.96,2) (20.35,3.53)`），半径约 3；
  - 桶沿 + 提手改成**一条路径**：桶沿是 `2.5–21.5 @ y14–18` 的胶囊（四段 `cubicTo` 收两端），
    提手是 `9.5–14.5` 的下垂半圆（圆心 y19.5、r 2.5），不再拆成两个 `drawRoundRect`；
  - 刷毛改成 `y 2–7.75 / 2–4.75`（原来第一根多出 0.75），r 0.75 保持半圆底；
  - 用 Python 解析 SVG 的 `d` 属性当基准，和实现并排渲染对比（`_shots/brush_compare.png`），
    96px 与 24px 两档都核对过，形状一致。
- 2.34（135）：**PUI 悬浮栏「其他」tab 换成 `brush-2.svg`**（油漆桶 + 刷子），并把**悬浮栏图标从 22dp 提到 24dp**。
  - 枚举 `PuiIcon.Blend` → `PuiIcon.Brush`；
  - 桶身用 `Path` 画梯形（上 `0.284–0.716 / 0.083`，下 `0.160–0.840 / 0.583`）填 45% 辅助色；
    两根刷毛 `0.302–0.364 / 0.083–0.323`、`0.469–0.531 / 0.083–0.198`、桶沿 `0.104–0.896 / 0.583–0.750`、
    提手 `0.396–0.604 / 0.740–0.917` 填实色；
  - `PuiFloatingNavBar` 的 `Modifier.size(22.dp)` → `24.dp`（栏高 56 − 上下 12 = 44dp，24 图标 + 2 间距 + 11sp 文字仍放得下）；
  - 顺带修了个隐患：`Touch` 和 `Selected` 原来是同一种「浅盘 + 实心盘」，几乎一样；
    `Touch` 改成三层同心（实-浅-实），两者现在能区分（`Touch` 目前无调用方，但避免以后踩坑）。
- 2.33（134）：**PUI 悬浮栏「其他」tab 再换成 `blend.svg`**（两个交叠圆，交集挖空）。
  - 枚举 `PuiIcon.Glass` → `PuiIcon.Blend`；
  - 两个圆 `r = 0.2083 s`，圆心 `(0.332, 0.5)` 与 `(0.707, 0.5)`；
    用 `Path.op(..., PathOperation.Difference)` 各自减掉对方，左圆填 45% 辅助色、右圆填实色 ——
    和 SVG 里两条「圆减去另一个圆」的路径等价；
  - 顺带删掉 `Glass` 留下的 `clipRect` import。
- 2.32（133）：**PUI 悬浮栏「其他」tab 的图标换成 `glass-1.svg`**（玻璃杯：上半浅、下半实）。
  - 枚举 `PuiIcon.Grid` → `PuiIcon.Glass`；
  - 用一条 `Path` 画出整只杯身（杯口 `0.253–0.744 / 0.083`，杯底 `0.188–0.812 / 0.917`，
    底部两个圆角用 `cubicTo`），先整只填 45% 辅助色，再用 `clipRect(top = 0.542s)` 把下半截盖成实色 ——
    这样上下两段的轮廓严格一致，不会出现接缝；
  - 底栏两个 tab 现在是 `Element`（尺寸）+ `Glass`（其他）。
- 2.31（132）：**「Dock 模糊背景」图标换成 `slider-vertical.svg`**（浅色圆角轨道 + 上下两条实心横轨）。
  - 枚举 `PuiIcon.Blur` → `PuiIcon.SliderVertical`（旧名字和新造型对不上了）；
  - 坐标按 `viewBox 0 0 24 24` 归一化：轨道 `0.115–0.885 / 0.192–0.808`（r 0.125，45% 辅助色）、
    上横轨 `0.180–0.820 / 0.083–0.146`、下横轨 `0.180–0.820 / 0.854–0.917`（r 0.031，实色）；
  - 顺带删掉不再使用的 `clipRect` import。
- 2.30（131）：**「强制任务栏」图标换成 `mobile.svg`**（浅色机身 + 实心听筒条 + 实心 Home 点）。
  坐标按 `viewBox 0 0 24 24` 归一化：机身 `0.167–0.833 / 0.083–0.917`（r 0.08，45% 辅助色）、
  听筒条 `0.417–0.583 / 0.198–0.260`（r 0.031）、Home 点 `(0.5, 0.731) r 0.073`，后两者实色。
  对应 SVG 里机身的 `opacity 0.4`。
- 2.29（130）：PUI 的**尺寸卡片内三行去掉图标**（任务栏高度 / 图标大小 / 触控区大小）。
  连同 2.27 去掉的「启用自定义尺寸」，整张卡片现在是纯文字 + 滑块，分隔线统一从 16dp 起。
  `Height` / `IconSize` / `Touch` 三个图标定义保留在 `PuiIcon` 里（暂时没有调用方），需要时可直接用。
- 2.28（129）：主题选择里的「已选中」标记从**勾**换成**同心圆包着实心圆**（Duotone Filled）。
  - 新枚举 `PuiIcon.Selected`：浅色外圆 `r 0.46`（45%）+ 实心内圆 `r 0.24`，20dp 下是标准单选按钮的观感；
  - 删掉不再使用的 `PuiIcon.Check`；
  - 两行（PUI / Material 3 Expressive）共用同一个选中标记，所以都会变。
- 2.27（128）：「启用自定义尺寸」这一行**去掉图标**（它是整组的开关，不是某一项设置）。
  - `PuiSwitchRow` 的 `icon` 改成可空，没图标时不占位；
  - `PuiDivider(startIndent)` 支持自定义左缩进：有图标 54dp、无图标 16dp，
    否则分隔线会缩进到一个空位上；
  - `PuiSliderRow` 的分隔线同步按 icon 是否存在选缩进（它本来就支持 icon = null）。
- 2.26（127）：**「尺寸」图标换成 `element-2.svg`**（左高条 + 右上/右下两个方块）。
  - 枚举 `PuiIcon.Sliders` → `PuiIcon.Element`，坐标直接按 SVG 的 `viewBox 0 0 24 24` 归一化：
    左条 `x 0.104–0.458 / y 0.083–0.917`（实色）、右上 `x 0.542–0.896 / y 0.083–0.458`、
    右下 `x 0.542–0.896 / y 0.542–0.917`（后两个用 45% 辅助色，对应 SVG 里的 `opacity 0.4`），圆角 0.10 s；
  - 只用在底栏「尺寸」tab（`PuiUi` 的 `icons` 和 `PuiFloatingNavBar` 的兜底都同步改名）。
- 2.25（126）：按用户提供的 Iconsax 截图**校准双色比例与造型**。
  - 浅色层 `30%` → **`45%`**：截图里 Iconsax 的浅层是明显的中灰，不是淡淡的底；
  - `Height` 改成截图里 `arrow-up-down` 的构造：**并排两支箭头**（左实心上、右浅色下），
    不再是一根竖线加两个箭头；
  - `Phone` 反相：**实心机身 + 浅色屏幕 + 浅色任务栏条**（原来机身是浅的）；
  - `Grid` 圆角 0.10 → 0.14、间距收窄，更接近截图里那种敦实的方块；
  - `IconSize` 内层圆角 0.14 → 0.10（原值让内方块变成了圆，和 `Touch` 撞形）。
- 2.24（125）：PUI 图标换成 **Iconsax Duotone Filled** 语言重画（md3e 不动）。
  - 关键差别：**纯实心色块，不用描边勾轮廓**（2.23 是「浅底 + 实色描边」的 outline 做法）；
  - 两层同色：主形 100%、辅助形 30%，圆角放大到 0.06–0.28 s，元素留 4%–6% 安全边距；
  - 逐行重画：`Sliders` 浅轨+实心钮、`Grid` 对角两实两浅、`Height` 浅竖条+上下实心箭头、
    `IconSize` 浅外框+实心内块、`Touch` 同心圆盘、`Round` 内外双层胶囊、
    `Phone` 机身+听筒+底部任务栏条、`GestureBar` 浅横条+实心斜杠、
    `Blur` 三段透明度渐变块（清晰→模糊）、`Glow` 中心亮点+四向光线+淡光晕、`Check` 浅底方块+实心勾；
  - 颜色仍走 `LocalWallpaperAccent`（壁纸动态主色）；
  - 用同一套坐标先离线渲染了 11 个图标的预览图核对形状（`_shots/icons_preview.png`），
    期间修掉两个问题：`Blur` 原来像骰子、`Glow` 和 `Touch` 都是同心圆分不清。
- 2.23（124）：PUI 主题页的图标**全部重画为 duotone 风格**（24dp，颜色跟随壁纸）。
  - 风格：同一颜色两个层次——底层 `color @ 22%` 的实心色块铺体量，上层实色描边勾结构；
  - 尺寸固定 24dp（`PuiIconView` 里 `.size(24.dp)`），线宽 `s * 0.075`，圆头圆角；
  - 颜色：新增 `LocalWallpaperAccent`（`dynamicLight/DarkColorScheme().primary`），
    `PuiIconView` 默认用它，所以图标跟着壁纸取色；PUI 自身的绿色调色板不受影响。
    系统不支持动态取色时退回 `colorScheme.primary`；
  - 元素按功能重画并重新对应到各行：
    `Sliders` 两条轨道+圆钮（底栏尺寸）、`Grid` 四宫格（底栏其他）、`Check` 圆角方块+勾（启用/已选中）、
    `Height` 上下双向箭头（任务栏高度）、`IconSize` 方块+四角缩放括号（图标大小）、
    `Touch` 同心圆（触控区）、`Round` 胶囊（Dock 圆角）、`Phone` 手机+底部条（强制任务栏）、
    `GestureBar` 横条+斜杠（隐藏手势指示条）、`Blur` 层叠方块+颗粒（Dock 模糊）、
    `Glow` 同心光晕+亮点（Dock 光效）；
  - 删掉不再使用的 `Info` / `Lock` / `Restore` / `Stop`。
- 2.22（123）：**UI 侧命名统一成 PUI**（用户要求「所有的旧命名文字、资源名称都改成 PUI」）。
  - 文件：`PuiUi.kt` / `PuiComponents.kt` / `PuiFloatingNavBar.kt` / `PuiTopBlur.kt`（四个文件同时改名）；
  - 标识符统一成 `Pui` 前缀：`PuiUi` `PuiContent` `PuiPageSize` `PuiPageMore` `PuiGroup` `PuiSwitch` `PuiSwitchRow`
    `PuiSlider` `PuiSliderRow` `PuiGhostButton` `PuiThemeRow` `PuiIcon` `PuiIconView` `PuiLight` `PuiDark`
    `PuiBarMetrics` `PuiTopFade` `rememberPuiTopBlurHeight` `LocalPui`；枚举 `AppThemeStyle.PUI`；
  - 资源：`R.string.theme_pui`（四套语言同步）；
  - 注释里把「ColorOS（旧名）」这类**指代本主题**的写法改成「PUI」；
    但「ColorOS 的模糊半径」「ColorOS 17 风格图标」「ColorOS 里方法重载多」这类**指代系统本身**的保留原样；
  - 配置值 `padtaskbar_theme = 1` 的数值没变（只改注释），旧设置不会失效；
  - 因为改了文件名，构建时用了 `clean assembleDebug`，并校验 APK 的 dex 里旧前缀出现 0 次、`Pui` 924 次。
- 2.21（122）：主题选择里的文案改名——`theme_pui` 从「ColorOS 风格 / ColorOS」改成
  **「PUI Themed 风格」/「PUI Themed」**，四套语言（en / zh / zh-rTW / zh-rHK）同步。
  只改显示文案，代码里的内部命名当时没动（2.22 才统一改成 PUI）。
- 2.20（121）：填色改回**完全不透明**（亮 `#FFFFFFFF` / 暗 `#FF000000`），模糊层保留渲染
  （`useNavBlur = true`）但被填色完全遮住、肉眼看不到。**alpha 就是模糊可见度的总开关**：
  想让模糊显形只改 `GLASS_FILL_LIGHT/DARK` 的 alpha（0xB3 ≈ 70%），不用动别处。
- 2.19（120）：**重新开启毛玻璃渲染**（`useNavBlur = true`）——把页面快照录进 `GraphicsLayer`，
  模糊烘焙在层自己的 `renderEffect` 上，画在 NavBar 的变形层里，所以拉伸出去的部分也有模糊。
  同时把填色从 `#FF` 放开到 **`0xB3`**（约 70%）：不透明的话模糊一点都看不见，两者互斥。
  描边/高光不变。
- 2.18（119）：**去掉二层背景**（选中胶囊）——`PuiUi` 调用点不再传 `showLens`（默认 false），
  选中态只靠图标/文字变色。`showLens` 分支保留在组件里，需要时一行就能打开。
- 2.17（118）：填色改成**完全不透明**——亮色 `#FFFFFFFF`、暗色 `#FF000000`。
  - 填色不透明后背后的模糊一点都看不见，所以 `PuiUi` 里加了一个 `useNavBlur = false` 开关，
    **关掉了整屏快照录制**（否则每帧都要录一遍全屏再高斯模糊，纯属白花性能）。要毛玻璃就把它打开 + 把 alpha 降到 0x99；
  - 描边反着来才看得见：亮色 `Black @ 0.08`（纯白底上白边等于没有）、暗色 `White @ 0.30`；
  - 顶部高光保持 `White 0.16`，亮色下不可见（无害），暗色下能看出上亮下暗。
- 2.16（117）：NavBar 填色**跟随系统明暗**——亮色 `#D5FFFFFF`、暗色 `#D4000000`（都是约 83% 不透明）。
  描边同步：亮色白色 0.75（在近白底上才立得住），暗色压到 0.30（全白边在深色玻璃上会显脏）。
  判定用 `isSystemInDarkTheme()`，和 `AppTheme` 选 `PuiDark`/`PuiLight` 是同一个来源，两者不会打架。
- 2.15（116）：**加回第二层「选中背景」**（`showLens = true`）——半透明着色胶囊（`primary`，静止 α 0.16 / 按下 0.26），
  只跟手和落位（`SettleSpring`，阻尼 1.0 不回弹），自己不放大、不缩放；外部切页时平滑跟过去。
  第一层保持 2.14 的「模糊 + `#99FFFFFF` 玻璃 + 高光 + 描边 + 阴影」。
- 2.14（115）：玻璃层改成**填色 `#99FFFFFF`**（60% 白），配一道很淡的顶部高光 + 0.5dp 白色描边；
  仍然没有选中背景，选中态由文字/图标颜色表达。模糊层保持 2.13 的「烘焙进快照层」方案。
  顺带把「快照为空」的灰色兜底去掉 —— 有填色层兜着，栏任何时候都不会隐形。
- 2.13（114）：**把模糊烘焙进快照层本身**，不再在 NavBar 里套 `graphicsLayer { renderEffect }` 再画层。
  2.12 的现象是「完全透明」——pager 自己画同一个层是正常的（页面显示没问题），说明 `record` 和 `drawLayer`
  本身没坏，问题出在「在带 renderEffect 的离屏层里再画一个 RenderNode」这一步。
  - `NavBackdrop` 改成持有两个 `GraphicsLayer`：`source`（原始内容，给页面显示）和 `layer`（自带
    `renderEffect = BlurEffect(...)` + `compositingStrategy = Offscreen`，给 NavBar 用）；
  - `navBackdropSource` 录两遍：先录 `source`，再让 `layer` 录「画 source」这一笔，最后页面显示 `source`；
  - NavBar 只做 `drawBehind { translate(-d) { drawLayer(backdrop.layer) } }`，不再有离屏层包裹；
  - `blurRadius` 参数从 `PuiFloatingNavBar` 移到 `rememberNavBackdrop(blurRadius)`。
  - 坑：`GraphicsLayer.compositingStrategy` 的类型是 `androidx.compose.ui.graphics.layer.CompositingStrategy`，
    不是 `...graphics.CompositingStrategy`（后者只用于 `graphicsLayer {}` 作用域）。
- 2.12（113）：**恢复页面快照 + 高斯模糊**（2.11 的实心药丸退回去）。
  - `rememberNavBackdrop()` + `Modifier.navBackdropSource()` + `backdrop` / `blurRadius` 参数全部回来；
  - 模糊层用 `graphicsLayer { compositingStrategy = Offscreen; renderEffect = BlurEffect(24dp, 24dp, Mirror) }`；
  - 比 2.10 多一层 `GLASS_TINT = 0.14` 的 surface 底色（压在模糊之上）：玻璃本体不至于完全隐形，
    也避免「快照失败 → 栏消失」这种看不出来的失败；
  - 快照层为空时仍退化成 `surface @ 0.55`；`navBackdropSource` 保持放 pager modifier 最外层。
- 2.11（112）：NavBar 回到**实心半透明药丸**，去掉整套「页面快照 + 高斯模糊」（2.09/2.10 实机上都没糊出来）。
  - 底色 `surfaceContainerHigh @ 0.78` + 顶部白色高光渐变 0.16 + 0.5dp 白色描边 0.42 + 14dp 阴影；
  - 保留四向拉伸（横向 ±18% / 纵向 ±35%、互相压扁收窄）与双向速度回弹；
  - 删除 `NavBackdrop` / `rememberNavBackdrop()` / `Modifier.navBackdropSource()` / `backdrop` / `blurRadius` 参数，
    `PuiUi` 的 pager 恢复成只有 `.progressiveTopBlur(blurH)`；APK 体积回到 2.08 的水平（少约 550KB）。
- 2.10（111）：修 **2.09 的 NavBar 模糊不生效**（截图上栏内是清晰内容，只剩高光和描边）。
  根因：`graphicsLayer { renderEffect = BlurEffect(...) }` **只设了 `renderEffect`，没设 `compositingStrategy`**，
  Compose 不会为此创建离屏层，效果被忽略 → 画出来的是一张「没糊的快照」，和页面完全重合，看起来就像没有背景。
  修法：补 `compositingStrategy = CompositingStrategy.Offscreen`（`Modifier.blur` 内部就是这两句一起设的）。
  另做两处加固：① 把 `navBackdropSource` 移到 pager modifier 的**最外层**，避免在 `progressiveTopBlur` 的
  `RuntimeShaderEffect` 图层内部执行 `record`（嵌套录制）；② 快照层为空时（`layer.size` 为 0）退化成半透明底色，栏不会整个隐形。
- 2.09（110）：PUI 悬浮栏改成**单层真毛玻璃**，并且**上下左右都能拉伸**（用户提供的新实现）。
  - 模糊由 NavBar 自己画在「会变形的那一层」里：`rememberNavBackdrop()` 把 pager 内容录进 `GraphicsLayer`，
    NavBar 用 `drawBehind { translate(-(barOrigin - backdrop.origin)) { drawLayer(layer) } }` 画回去，
    外面套 `renderEffect = BlurEffect(24dp, 24dp, TileMode.Mirror)`。
    因为模糊和 NavBar 在同一个变形层里，**被额外拉出来的地方也有模糊**（旧的独立模糊层做不到这一点）。
  - 接入方式变了：pager 加 `.navBackdropSource(backdrop)`，NavBar 传 `backdrop = backdrop`，
    两者必须是兄弟。**删除** `PuiBarBlur.kt`（`capsuleBackdropBlur` 的 AGSL 胶囊模糊 + `G3CapsuleShape`），
    否则会和 NavBar 自己的模糊叠成两层；`PuiBarMetrics` 移到 `PuiFloatingNavBar.kt`。
  - 静态视觉只剩「一道很淡的顶部高光 + 0.5dp 白色细描边」，没有填色背景、没有选中背景（`showLens` 默认 false）。
  - 纵向也能拉：`MAX_PULL_Y = 0.35`，`scaleY = (1+|py|)(1-|px|·0.25)press`、`translationY = py·h/2`；
    横向拉长时纵向压扁 0.15，纵向拉长时横向收窄 0.25。松手两个方向各带自己的 `velX`/`velY` 回弹。
- 2.08（109）：去掉 PUI 悬浮栏的**第二层（选中背景胶囊）**，只剩玻璃本体；选中态回到「图标 + 文字变色」。
  连带删除 `lens` Animatable、`lensAlpha`、`SettleSpring`、`Modifier.offset`/`IntOffset`；
  松手判索引改用按下/拖动记录的 `lastX`（`nearest(slotLeft(lastX) + releaseV*0.08f)`），不再依赖动画进度。
- 2.07（108）：PUI 悬浮栏**改成两层结构，弹跳从「选中块」移到「整条 NavBar」**（用户提供的新实现）。
  - 第一层 NavBar 本体：半透明玻璃（`surfaceContainerHigh @ 0.70` + 顶部白色高光渐变 + 0.5dp 描边 + 14dp 阴影），不再是实心药丸；
  - 第二层选中背景：半透明主色胶囊（静止 α 0.16 / 按下 0.26），**只跟手、只落位，自己不放大不回弹**；
  - 按下：整条放大 1.05（`spring(0.40, 157.91)`）+ 朝按下一侧「顶」一下；
  - 拖动：`scaleX = 1 + |pull|`、`translationX = pull × w/2`，两者抵消远端位移 → **远端不动、近端跟手**；
    拉长时 `scaleY = press × (1 - |pull|×0.35)` 纵向压扁；上限 `MAX_PULL = 0.18`；
  - 松手：`pull` 带 `pullVel` 回 0（`spring(0.45, 246.74)`）→ 过冲到另一侧再晃几下；单点一下也会左右晃；
  - 标签反向缩放 `1/scaleX`、`1/scaleY`，文字图标不跟着变形；
  - 手势挂在**不变形的外层** Box 上，所以拉伸时触摸坐标不漂移。
  - 保留 1.96 起的「图标在上文字在下」和 2.01 的触点光效；光斑位置按 `(pos - center - tx)/scale` 反算回内层坐标，
    否则一拉伸就跟着跑偏。
  - 补齐两个老坑：`selectedIndex`/`onSelect` 走 `rememberUpdatedState`；点按用按下位置 `downLens` 判索引（不用还没到位的 `lens.value`）。
- 2.06（107）：PUI 悬浮栏把**选中块**加回来，改成「放大镜」形态——按下时放大到 1.14 倍（阻尼 0.40 软弹簧，
  会过冲再落定）+ 上浮约 1.4dp，并 `snapTo` 立刻跳到手指下；松手弹回 1 倍、落到最近的 Tab。
  1.96 那版实心药丸太像「二层背景」，这版换成**半透明主色染色 + 1dp 细描边**（静止 α 0.13 / 按下 0.23），
  镜片比 Tab 槽位向内缩 6dp，放大后仍在 56dp 胶囊内、不会被裁。
- 2.05（106）：滑块拖动**每跨 5 个单位震一次**（`HapticFeedbackType.SegmentTick`）。`lastHapticValue` 记上次震动的值，
  拖动开始时按按下位置重置基准（不会一按就震）；高度/图标/触控 20–100 约 16 次，圆角 50–100 约 10 次。
- 2.04（105）：页面**滑到最顶/最底**时给一次触感（`GestureThresholdActivate`）。`ScrollEdgeHaptic` 用 `snapshotFlow`
  把位置归一成 顶/中/底，`distinctUntilChanged().drop(1)` → 只在「进入边界」那一刻触发，不会每帧震。
- 2.03（104）：PUI 开关加触感——开 `ToggleOn`、关 `ToggleOff`（Expressive 未改）。
- 2.02（103）：滑块拖动时光斑**留在轨道内**。手指跑到滑块上下之外时，`clampToTrack()` 把光斑中心夹在
  `[cy-12dp, cy+12dp]` 的轨道带里，配合 `clipPath` 保证光效只出现在拖动条范围内。
- 2.01（102）：PUI 悬浮栏加触点光效——76dp 白色径向渐变（α 0.34）画在底色之上、图标之下，外层 `.clip(shape)` 裁在胶囊里；
  淡入 140ms / 淡出 260ms。
- 2.00（101）：PUI 滑块整体缩小（触摸区 36dp / 轨道 24dp / 圆钮 16dp）+ 触点光效。
  光效用 `clipPath(RoundRect(轨道))` 裁在轨道内；绘制顺序 底轨 → 已选段 → 光效 → 圆钮。
- 1.99（100）：按用户要求**删除 PUI 卡片、提示卡、幽灵按钮的触点光效**（`Modifier.puiTouchGlow` 一并删掉）。
  桌面 Dock 的光效在 `MainHook` 里，是另一套实现，不受影响。
- 1.98（99）：PUI 悬浮栏整体缩小——`itemWidth` 104 → 88dp、`barHeight` 64 → 56dp（整栏 188×56），图标 24 → 22dp；
  `PuiBarMetrics` 同步，保证背景模糊区与胶囊严格重合。
- 1.97（98）：悬浮栏图标 20 → 24dp、文字 12 → 11sp、间距 3 → 2dp。
- 1.96（97）：悬浮栏去掉「二层背景」（选中块药丸 + `pressScale`/`stretch`），Tab 改成**图标在上、文字在下**的 `Column`，
  图标换成 ColorOS 风格线性图标，选中色改为 `primary`。
- 1.95（96）：修 PuiFloatingNavBar **点按不切页**。根因是 `pointerInput(n, itemW)` 的 key 里没有 `selectedIndex`/`onSelect`，
  块内永远读到首次组合的值 → 用 `rememberUpdatedState` 包一层。
- 1.94（95）：修点按的另一半——按下时 `offset.animateTo` 还没到位就算索引 → 改 `snapTo`，并用 `moved` 标记区分点按/拖动。
- 1.93（94）：PUI 悬浮栏换成用户提供的 `PuiFloatingNavBar`（独立文件，`awaitEachGesture` + `VelocityTracker`），
  `PuiBarMetrics` 高度同步 64dp。
- 1.92（93）：PUI 悬浮栏加跟手拖动 / 橡皮筋 / 形变 / 落位回弹 / 过格触感（`Animatable` 版本）。
  坑：`animation.core.animate(...)` 解析到 internal 重载，全部改用 `Animatable.animateTo/snapTo`。
- 1.91（92）：提示卡改用非线性缓动——进入 `tween(360, CubicBezierEasing(0.18,1.35,0.32,1))`（末段轻微过冲），
  退出 `tween(240, CubicBezierEasing(0.45,0,0.9,0.35))`（慢起快收）。
- 1.90（91）：提示卡加 `scaleIn/scaleOut`（原点在顶部中央），解决纯 `expandVertically` 把文字一条条切出来的问题。
- 1.89（90）：提示卡弹簧改 `spring(0.5, 300)`（更弹更慢）。
- 1.88（89）：尺寸提示卡加**展开/收起动画**（`AnimatedVisibility` + `expandVertically`），并缓存 `lastHint`，
  避免退场时卡片先变空白。
- 1.87（88）：去掉 PUI 悬浮栏胶囊**外围的模糊光晕**。羽化 `smoothstep(-feather, 0.0, dist)` 只在内侧生效。
- 1.86（87）：悬浮栏去掉底部柔光、提高透明度（暗色 `#1F1F1F @ 0.55`、亮色 `White @ 0.46`）。
- 1.85（86）：悬浮栏改实心（暗色 `#1A1A1A @ 0.92`），阴影改成只在底部可见的 `drawBehind` 渐变胶囊。
- 1.84（85）：PUI 悬浮栏改**毛玻璃胶囊**——新增 `PuiBarBlur.kt`（AGSL 胶囊 SDF 背景模糊 + `G3CapsuleShape` 连续圆角），
  挂在 pager 的 `graphicsLayer` 上，不需要复制内容。
- 1.83（84）：Expressive 悬浮栏缩小成 220×56dp 小胶囊，弹簧 `spring(0.85, 520)` 几乎不过冲，加 `coerceIn(0f,1f)` 兜底。
- 1.82（83）：PUI 暗色改**纯黑背景 `#FF000000` + 卡片 `#FF1A1A1A`**（`surfaceContainerHighest` 用 `#262626` 留层次）。
- 1.81（82）：精简 Dock 光效开关说明文案（四套语言同步）。
- 1.80（81）：桌面 Dock 触点光效**加开关**（默认开）。`dockGlowOn()` 在每次触摸里 300ms 节流重读 `Settings.System`，
  拨开关不用重启桌面。
- 1.79（80）：Dock 光斑裁剪区**居中重建**。`mDockerBackgroundDrawable.getBounds()` 的坐标不一定在 Hotseat 空间里，
  直接拿 l/t/r/b 会整体偏移 → 只取宽高、在 View 里居中重建。
- 1.78（79）：Dock 光斑改按**背景 drawable 的 bounds** 裁剪（View 比胶囊大，按 View 裁会露出直角）。
- 1.77（78）：Dock 光斑裁剪到背景形状内（`clipPath` 用和背景同一条圆角路径，按 `w x h @ r` 缓存）。
- 1.76（77）：**桌面 Dock 加触点光效**（`DockGlow extends Drawable`，`seat.setForeground`，
  hook `ViewGroup.dispatchTouchEvent` 只观察不消费）。
- 1.75（76）：尺寸提示（「触控区大于任务栏高度…」）从「其他设置」移到「尺寸与圆角」页，两套主题同步。
- 1.74（75）：Expressive 也换成 `progressiveTopBlur`，删除 `TopGradientBlur.kt`。两套主题共用同一套顶部模糊。
- 1.73（74）：PUI 顶部改用 **AGSL 逐像素渐变模糊**（用户提供的 `PuiTopBlur.kt`）——
  `r = maxR * t * (2-t)`，越靠顶端越糊；48 次黄金角采样。
- 1.72（73）：PUI 顶部改用「复制内容 + `Modifier.blur`」。查到 `TopGradientBlur` 的降采样方案**从来没糊过**
  （放大没生效），而 `GraphicsLayer.toImageBitmap()` 是 suspend，位图缩放走不通。
- 1.71（72）：用 `javap` 确认 **Android 没有「模糊某个 View 背后内容」的公开 API**
  （`View.setRenderEffect` 只糊自己，`Window.setBackgroundBlurRadius` 是整窗），1.70 的写法直接撤回。
- 1.69（70）：PUI 任务栏预览胶囊左右留 10dp 边，不再贴画布边缘。
- 1.68（69）：顶部加回遮罩（四停靠 `0→0.72 / 0.42→0.52 / 0.75→0.18 / 1→0`），保证标题可读。
- 1.67（68）：PUI 顶栏改成参考示例——**标题固定在顶上压在模糊带之上**，内容从下面滚过去被糊掉。
- 1.66（67）：修渐隐层铺满全屏。`drawRect(brush = ...)` **不传 size** 时用的是整个绘制区域，
  做局部渐变必须显式给 `size`（当时整页上半被洗白）。
- 1.65（66）：PUI 顶部加「背景色渐隐」过渡（`TopGradientBlur` 新增 `fadeColor`）。
- 1.64（65）：主题切换加**从点击点圆形展开**动画——双层渲染 + `CircleReveal : Shape`（`addOval`），
  `tween(520, FastOutSlowInEasing)`，半径取圆心到四角最远距离。
- 1.63（64）：触点光效补上**淡入/淡出动画**。根因是绘制条件用了 `at != null`，松手瞬间条件就不成立了 →
  另存 `lastPos`，只以 `alpha` 作条件。
- 1.62（63）：光效放大加亮（半径 72 → 150dp、α 0.16 → 0.34，三停靠渐变）。
- 1.61（62）：触点光效铺到所有 PUI 卡片（`Modifier.puiTouchGlow`，`PointerEventPass.Initial` 只观察不消费）。
- 1.60（61）：PUI 悬浮栏改成 200×56dp 小卡片 + 跟手回弹（`spring(0.45, 320)`）+ 拉伸 + 触点光效。
- 1.59（60）：去掉进度条的分段点（`segments` 默认 0，画点逻辑保留）。
- 1.58（59）：绿段与圆钮之间留 5dp 余量（`activeW = thumbX + thumbR + endPad`），形成一圈绿色包边。
- 1.57（58）：圆钮 24 → 20dp，行程两端各留 4dp，`valueAt` 的 inset 同步。
- 1.56（57）：绿段要**包住**圆钮（`activeW = thumbX + thumbR`），不是压在绿灰交界处。
- 1.55（56）：修「已选段退化成透镜」——`drawRoundRect` 圆角会被夹到 `width/2`，改成 `width = max(thumbX, trackH)`；
  刻度点加安全区，永远落在胶囊直边上。
- 1.54（55）：PUI 滑块加分段刻度点（已选白 0.95 / 未选 0.38，跳过圆钮覆盖范围）。
- 1.53（54）：PUI 滑块按设计稿重做——厚胶囊轨道（30dp）+ 内嵌白色圆钮（24dp），已选段实心到圆钮。
- 1.52（53）：PUI 换掉残留的 M3 控件——新增 `PuiComponents.kt`（`PuiSwitch` / `PuiSlider` /
  1.8dp 线性描边的 `PuiIconView`），底栏改 20dp 圆角矩形；`PuiUi.kt` 里已无 `material3.Icon/Slider/Switch`。
- 1.51（52）：两套主题改为**两套独立实现**——`ExpressiveUi.kt`（一项一卡 / tonal / 胶囊按钮 / 横排底栏）与
  `PuiUi.kt`（分组卡 + 分隔线 / 线性图标 / 矩形按钮 / 竖排底栏），只共享状态与主题令牌。
- 1.50（51）：参考 `PUI 示例` 的组件语言重构界面——分组标题、行内图标、统一行高与间距；
  两套主题（PUI / Expressive）共用同一套结构，只换配色 / 字阶 / 圆角 / 开关强调方式。
- 1.38（39）：全页面换成 **Material 3 Expressive** 视觉——自建 `Typography`（displaySmall 40sp Bold 等）/ `Shapes`（卡片 32dp）、
  开关卡片开启时整块 `secondaryContainer`、按钮改 56dp 胶囊、预览卡换 tonal 浅底。
- 1.37（38）：底栏指示块从 iOS 液态玻璃改成 **Material 3 Expressive** 样式——`secondaryContainer` 胶囊指示块 +
  低阻尼弹簧位移 + `surfaceContainer` 容器，去掉 GraphicsLayer 采样与模糊（`MotionScheme` / `MaterialExpressiveTheme`
  在 material3 1.4.0 里是 internal，用等价参数实现）。
- 1.35（36）：玻璃底栏的滑动指示块加上**真实背景模糊**——页面内容录进 `GraphicsLayer`，指示块内按偏移重绘并 `blur(18dp)` 再裁成胶囊，
  另叠一层玻璃染色与上亮下暗的高光边。
- 1.34（35）：设置页**整体重写为 Jetpack Compose**（`MainActivity.kt` / `UiState.kt` / `SettingsScreen.kt`），
  删除全部 XML 布局与自定义 View（`LiquidGlassBar` / `SlidePageLayout` / `TaskbarPreviewView` / `ProgressiveBlur`）；
  两页改用 `HorizontalPager`，玻璃底栏与预览改用 `Canvas` 绘制；依赖精简为 compose ui/foundation/material3。
- 1.33（34）：底栏按 AndroidLiquidGlass 重做（`LiquidGlassBar`：玻璃胶囊 + 镜面高光 + 滑动玻璃指示块 + 强调色），替换原来的 MaterialCardView 胶囊。
- 1.32（33）：底部悬浮栏支持左右滑动翻页（跟手拖动 + 松手回弹，超过 18% 宽度才翻页），点击 tab 仍然正常。
- 1.31（32）：页面切换改成**左右平滑翻页**（新增 `SlidePageLayout`：两页并排、`scrollX` 动画 300ms），替换原来的淡入 + 位移。
- 1.30（31）：页面切换加过渡动画（淡入 + 水平滑入 220ms 减速插值，标题同步淡入），并记住当前页（旋转后不跳回第一页）。
- 1.29（30）：修**横屏闪退**。构建目录里残留了 1.28 已删除的 `layout-w600dp-land/activity_main.xml`（旧双栏布局），
  横屏时系统优先用它，里面没有 `tab_one` / `tab_two` → `findViewById` 返回 null → `setOnClickListener` NPE。
  已删除残留文件，并给 `tabOne` / `tabTwo` / `bottomBar` 加了判空，任何布局变体缺这些视图都不会崩。
- 1.28（29）：设置页拆成**两个页面**（尺寸与圆角 / 其他设置），底部加悬浮胶囊栏切换；移除横屏双栏布局，统一单栏限宽 680dp。
- 1.27（28）：**回退 1.26 的有害改动，并撤掉「模糊深度」滑块**。
  `setBlurParams(int,int,int,int)` 的四个参数是 `(blendMode, blendColor, mixColor, 未使用)`，
  **根本没有模糊半径** —— 1.26 把第 3 个参数当半径替换，实际改的是混合色，背景因此变脏变糊。
  模糊强度由 `com.oplus.posteffect` 的 `OplusBlurParam` 决定（系统级），桌面没有暴露按视图调节的入口，
  所以这个滑块从 1.5 起就一直是个假控件，1.27 直接移除；`padtaskbar_blur_depth` 不再读写。
- 1.25（26）：Dock 圆角的取值范围从 0–100% 收窄到 **50–100%**（`Cfg.RADIUS_MIN` 改成 50，滑块 `valueFrom` 同步），四套语言文案一起改。
- 1.20（21）：文案调整——「桌面任务栏模糊背景」改为「桌面 Dock 栏模糊背景」（这个模糊作用在桌面底栏，不是应用内任务栏，旧名字容易误解），四套语言同步。
- 1.19（20）：修 1.18 的「100% 变蛋形」。1.18 把角长乘了 1.2，横向比纵向铺得开，两端被拉长显尖；
  现在角长严格等于半径（`a = min(R, w/2, h/2)`），控制距离 0.6a —— 轮廓回到标准胶囊，
  肩部曲率仍是缓入的。
- 1.18（19）：Dock 圆角改成 **iOS 式连续圆角**（每角两段三次贝塞尔、端点曲率为 0、角长 = R×1.2）。
  纯圆弧在直边与圆弧的交界处曲率突变，大圆角时看着像被削了一刀；连续圆角让肩部渐变过渡。
  注意和 1.14 那版「G3」不同：那版把角长铺到水平方向（ax 可远大于 ay），大圆角时两端被拉长收窄才发尖；
  这版 ax、ay 同步，不会变形。
- 1.17（18）：Dock 圆角从 G3/连续曲率改回 **AOSP 标准圆弧**（`Path.addRoundRect`）。
  G3 把角长铺到边上，过渡区被拉长，直边切进圆弧的位置看着尖；圆弧切点虽然曲率突变，
  但视觉更圆润干净。半径映射不变（当时是 0–100%，100% = 胶囊）。
- 1.16（17）：Dock 圆角从「dp」改成「占高度一半的百分比」，0–100 % 全程都有变化，
  且 **100 % 就是两端半圆的胶囊**（原来按 dp 铺到水平方向，最大档会收窄成尖尖的流线形）。
  默认值改成 100 %，打开开关时视觉上不跳。UI 数值胶囊显示 `%`。
- 1.15（16）：修 1.14 把 Dock 背景搞没的问题。1.14 用 `saveLayer` + `DST_IN` 遮罩包住背景 drawable，
  但这台机器上背景是 `RenderEffectDrawable`（**backdrop** RenderEffect 的 RenderNode，采样自己背后的内容），
  套进图层后背后什么都没有 → 模糊变空、整个背景消失。改成给 RenderNode 设 outline 裁剪（不额外开图层），
  拿不到 RenderNode 时自动退回「直接设桌面圆角 + 夹到高度一半」
- 1.14（15）：Dock 圆角改成**自己裁切**，0–100 dp 全程都有变化。原来直接改桌面的圆角，
  而圆弧半径最大只能到「高度 / 2」（这台机器 ≈40 dp），超过就成胶囊、再怎么设都不变。
  现在把背景 drawable 包一层 `DockShapeDrawable`，用「连续曲率（G3 近似）圆角」路径做抗锯齿遮罩
  （`saveLayer` + `DST_IN`），角长可超过高度一半、两端随半径增大逐渐收窄；桌面自己的圆角置 0
- 1.13（14）：**移除任务栏圆角功能**，只保留 Dock 栏圆角。任务栏背景分四层各自算 `高度 × 0.36`
  且有一层走自定义 `GradientStrokeShader`，任何单层改动都会和其它层错位、四角「支棱」，
  收益远小于成本，整块删掉（`hookTaskbarRadius`、`task_bar_bg_radius` dimen 覆盖、预览图圆角、
  对应的 UI 行与四套语言文案）；`padtaskbar_radius_taskbar_on/_dp` 两个键不再读取
- 1.12（13）：补齐任务栏背景的**第四层**——渐变描边（`mHighlightStrokeDelegate` → `GradientStrokeShader`）
  的半径存在自己的字段里，既不走 `Canvas.drawRoundRect` 也不走 `getBackgroundRadius`，1.11 没覆盖到，
  所以非原值时那一圈描边仍按 `高度 × 0.36` 画，在四角「支棱」出来。
  现在在阴影容器的 onDraw 里把它的半径同步成同一个值（保留 CornerType / 权重）
- 1.11（12）：修 1.10 引入的问题——任务栏背景是**分层绘制**的，1.10 只改了模糊层的 SurfaceControl 圆角，
  阴影 / 描边层里硬编码的 `高度 × 0.36` 没变，两层对不上，于是非原版数值时背景四角「突出」、渲染异常。
  现在在同一 ThreadLocal 作用域内连 `Canvas.drawRoundRect` 的半径一起替换，三层用同一个值
- 1.10（11）：修 1.9 的两个问题——
  ① 任务栏圆角不生效：原来改的 `OplusTaskbarView.mRadius` 是死代码（`mBgRect` 永远是空 Rect），
  改挂 `OplusHotseat.getBackgroundRadius` / `getSmoothBackgroundRadius`（用 ThreadLocal 限定在任务栏背景视图内）；
  ② Dock 圆角超过约 40 dp 后失效：`SmoothRoundDrawable` 用未夹紧的半径重建平滑路径会崩，
  现在一律夹到「背景高度 / 2」，并在每帧补一次（构造时高度可能还是 0）
- 1.9（10）：新增「圆角」卡片——任务栏圆角与 Dock 栏圆角**各自独立**开关 + 0–100 dp 滑块，默认关闭保持原版，
  越界统一夹到 [0,100]；任务栏走 `task_bar_bg_radius` dimen，Dock 走 `setBlurCornerRadius` /
  `getHotseatNormalBgDrawable`；预览图同步显示任务栏圆角；四套语言补 9 条文案
- 1.8（9）：找到 1.6 / 1.7 完全没效果的根因——`OplusHotseat.onDraw` 里
  `AppFeatureUtils.isFoldScreen()` 这道**入口判断**在手机上恒为 false，`updateDockerBgIfNecessary()` 从来没被执行过。
  改为在 `onDraw` 之前自己调它，并把 `mBackgroundVisible` 置 true、背景 alpha 强制拉回 255；
  兜底不再写 `mDockerBackgroundDrawable`（避免挡住桌面自己后续建模糊背景）；兜底加节流；
  新增 `dock summary` 汇总日志
  - 构建修复（同一版本号，1.8 此前从未构建成功）：英文 `blur_summary` 里 `launcher's own` 的单引号
    没转义，aapt 报 `Invalid unicode escape sequence`；`mShortcutsAndWidgets` 强转成 `View` 后调
    `getChildCount()` 也编不过（应为 `ViewGroup`）；重复挂了一次 `OplusHotseat` 构造函数 Hook，已去重。
- 1.7（8）：底栏背景加了三级兜底（桌面 blur → `OplusBlurProperties.prepareBlur` → `getHotseatNormalBgDrawable` → 半透明胶囊），
  修掉 1.5 里 `getBlurDrawable` 少取一层导致的 `NoSuchMethodError`；补 `OplusHotseat` 构造后的保险触发点；
  加全链路诊断日志（`dock:` 前缀）
- 1.6（7）：修正 1.5 的落点错误——模糊背景改为加在**桌面首页底栏**（`OplusHotseat` docker 背景），
  放行 `isFoldScreenExpanded` / `isSupportNewBlur` / `mBackgroundVisible` 三道拦截，深度用 `OplusBlurManager` 直接调半径
- 1.5（6）：新增模糊背景开关 + 深度滑块（落点错误，1.6 已改为桌面底栏）
- 1.4（5）：minSdk 36 / targetSdk 37 / compileSdk 37；AGP 升级到 9.2.1、Gradle 9.4.1（DSL 改为属性赋值写法）；去掉不再需要的 API 版本判断
- 1.3（4）：清理工程里残留的旧包名空目录（`{java/com/example/padtaskbar,...}`），包名、目录、`xposed_init` 全部一致
- 1.2（3）：顶部模糊加深（半径 28dp、缓出曲线、72dp 区域）；页面显示版本号
- 1.1（2）：此前所有功能（设置页、双栏、手机强制任务栏、隐藏手势条、多语言、顶部渐变模糊、旋转重置修复等）

---

## 十、已知问题：17.3.12 桌面 ANR（表现为「闪退」）

### 现象

OnePlus PYB110（ColorOS 17 / Android 17 / 桌面 **17.3.12**）开启模块后，桌面被系统杀掉并重启，
用户侧看起来就是「闪退」。

### 日志证据（LSPosed 报告 2026-10-22 20:25）

**不是 Java 崩溃**——整份 `full.log` 里 `FATAL EXCEPTION` 计数为 0。真正的链路是 ANR：

```
E ActivityManager: ANR in com.android.launcher
E ActivityManager: Reason: Input dispatching timed out
    (e5e4032 Taskbar is not responding. Waited 5000ms for MotionEvent(... action=OUTSIDE ...))
I ActivityManager: Killing 15766:com.android.launcher (adj 100): user request after error
I ActivityManager: Start proc 1756:com.android.launcher for activity {...Launcher}
```

ANR 时各线程状态：

| 线程 | 卡在 |
|---|---|
| main | `HardwareRenderer.syncAndDrawFrame` → 等渲染线程完成绘制 |
| RenderThread | `dequeueBuffer` → `BBQBufferQueueProducer::waitForBufferRelease`，等缓冲区释放 |

也就是**渲染管线停顿**：主线程等渲染线程，渲染线程等不到可用的图形缓冲区，
5 秒内没处理输入事件 → 输入超时 → ANR → 系统杀进程 → 桌面重启。

崩溃前 launcher 侧还有反复的窗口尺寸处理：

```
W VRI[Taskbar]: handleResized abandoned!   × 5
```

### 已排除

- **尺寸 hook**：崩溃时配置是 `h=44 icon=26 touch=42`，全是默认值；
  已核对 17.3.12 的 `oplus_taskbar_height_normal` / `oplus_taskbar_icon_size` /
  `oplus_taskbar_icon_touch_size_height` 原版值就是 **44 / 26 / 42 dp**（且无配置变体），
  我们算出来的 px 与系统一致。仍按预防性加固改成「默认值不介入」（见 2.72）。
- **Dock 模糊 / 圆角**：当时那份日志里没有 `hooked dock blur` 记录，这两个 hook 未生效。
- **Java 异常**：launcher 进程内没有任何 `Exception` / `FATAL`。

### 目前判断

不响应的窗口是 **Taskbar**，而任务栏只可能来自「手机强制开启任务栏」（`forcePhone`）——
崩溃时该开关为 `true`。因此嫌疑集中在强制创建任务栏这条实验性路径上：
手机上本来没有任务栏，强制创建后窗口测量/绘制与 ROM 的 DeviceProfile 预期不一致，
表现为反复 resize 与渲染停顿。

### 定位方法（一步二分）

关掉「手机强制开启任务栏」→ 保存并重启桌面 → 观察是否还闪退：

- **不再闪退** → 确认是 `forcePhone` 路径，后续需要针对 17.3.12 的任务栏窗口做适配；
- **仍然闪退** → 与任务栏无关，需要新的日志（`adb logcat` 抓 ANR 前后 1 分钟）继续定位。
