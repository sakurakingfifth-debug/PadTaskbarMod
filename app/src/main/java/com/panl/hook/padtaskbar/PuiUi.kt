package com.panl.hook.padtaskbar

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.toArgb
import android.view.View
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.abs
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop

/** 提示卡进出动画：非线性缓动常量。 */
private const val ENTER_MS = 360
private const val EXIT_MS = 240
private val EnterEasing = androidx.compose.animation.core.CubicBezierEasing(0.18f, 1.35f, 0.32f, 1f)
private val ExitEasing = androidx.compose.animation.core.CubicBezierEasing(0.45f, 0f, 0.9f, 0.35f)

/**
 * PUI 版界面 —— 和 Material 3 Expressive 版是**两套独立的实现**，不共用骨架。
 *
 * PUI 的结构特征：
 * - **分组卡片 + 行内分隔线**：一个分组是一张白卡，卡里多行之间用 1dp 细线分隔
 *   （Expressive 是「一项一张卡」，没有分隔线）；
 * - 行高 64dp，左侧是**线性图标**（不套彩色方块），标题 16sp、副标题 12sp 灰；
 * - 滑块行的数值用主色文字显示在右侧，滑块通栏；
 * - 按钮是 12dp 圆角矩形（Expressive 用胶囊）；
 * - 底部导航是白底胶囊，**图标在上、文字在下**，选中项用浅绿胶囊包住
 *   （Expressive 是图标与文字横排）。
 */
@Composable
fun PuiApp(ui: UiState) {
    PuiContent(ui)
}

@Composable
private fun PuiContent(ui: UiState) {
    val pagerState = rememberPagerState(initialPage = ui.page.coerceIn(0, 1)) { 2 }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(pagerState.currentPage) { ui.page = pagerState.currentPage }
    LaunchedEffect(ui.message) {
        val m = ui.message
        if (m != null) {
            ui.message = null
            snackbar.showSnackbar(m)
        }
    }

    val scrollA = rememberScrollState()
    val scrollB = rememberScrollState()
    val statusBarDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val blurH = rememberPuiTopBlurHeight()

    Box(Modifier.fillMaxSize()) {
        // 毛玻璃：pager 的图层自带「NavBar 形状蒙版 + 系统原生 RenderEffect 模糊」，蒙版跟着 NavBar 拉伸。
        // NavBar 必须是 pager 的兄弟，不能放进去。
        //
        // 模糊用系统原生 RenderEffect（Compose BlurEffect → RenderEffect.createBlurEffect），默认半径 24dp。
        // NavBar 填色 alpha 为 0xB3（约 70%），模糊透出约 30%；想更明显调小 GLASS_FILL_LIGHT/DARK 的 alpha。
        // 完全不想要这层的话，把 useNavBlur 改成 false 省掉每帧录制。
        val useNavBlur = true
        val backdrop = rememberNavBackdrop().takeIf { useNavBlur }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                // 录快照的节点放最外层：避免在 progressiveTopBlur 那个 RuntimeShaderEffect
                // 图层内部执行 record（嵌套录制容易出问题）。快照因此会带上顶部模糊，但 NavBar 在底部，
                // 取到的区域不受影响。
                .then(if (backdrop != null) Modifier.navBackdropSource(backdrop) else Modifier)
                .progressiveTopBlur(blurH, backdrop = backdrop)
        ) { page ->
            if (page == 0) PuiPageSize(ui, scrollA, blurH)
            else PuiPageMore(ui, scrollB, blurH)
        }

        // 渐隐遮罩：让状态栏图标和标题更清楚
        PuiTopFade(height = blurH)

        // 固定标题：压在模糊带之上，内容从下面滚过去被糊掉（参考 PUI 示例的顶栏）
        // 左边距 28dp = 页面 16dp + PuiGroup 标题的 12dp，和卡片标题左边缘对齐
        Text(
            text = stringResource(
                if (pagerState.currentPage == 0) R.string.page_size else R.string.page_more
            ),
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 28.dp, top = statusBarDp + 10.dp)
        )

        PuiFloatingNavBar(
            items = listOf(
                stringResource(R.string.tab_size),
                stringResource(R.string.tab_more)
            ),
            icons = listOf(PuiIcon.Element, PuiIcon.Brush),
            selectedIndex = pagerState.currentPage,
            onSelect = { scope.launch { pagerState.animateScrollToPage(it) } },
            backdrop = backdrop,
            // 不要二层背景（选中胶囊）：showLens 默认 false，选中态只靠文字/图标变色
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    bottom = PuiBarMetrics.bottomMargin +
                            WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                )
        )
    }
}

// ---------------- 页面一 ----------------

@Composable
private fun PuiPageSize(ui: UiState, scroll: androidx.compose.foundation.ScrollState, topPad: Dp) {
    ScrollEdgeHaptic(scroll)
    val hint = buildHintText(ui)
    // 收起时 hint 已经变空，用最后一次非空文案撑住，避免退场动画里出现空卡片
    var lastHint by remember { mutableStateOf(hint) }
    LaunchedEffect(hint) { if (hint.isNotEmpty()) lastHint = hint }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(start = 16.dp, end = 16.dp, top = topPad + 12.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {

        PuiGroup(title = stringResource(R.string.preview_title)) {
            PuiPreview(ui)
        }

        PuiGroup(title = stringResource(R.string.sizes_title)) {
            PuiSwitchRow(
                icon = null,
                title = stringResource(R.string.enable_title),
                subtitle = stringResource(R.string.enable_summary),
                checked = ui.enabled,
                onChange = { ui.enabled = it },
                showDivider = true
            )
            PuiSliderRow(
                icon = null,
                label = stringResource(R.string.row_height),
                value = ui.height,
                enabled = ui.enabled,
                min = Cfg.MIN,
                max = Cfg.MAX,
                suffix = "dp",
                showDivider = true
            ) { ui.height = it }
            PuiSliderRow(
                icon = null,
                label = stringResource(R.string.row_icon),
                value = ui.icon,
                enabled = ui.enabled,
                min = Cfg.MIN,
                max = Cfg.MAX,
                suffix = "dp",
                showDivider = true
            ) { ui.icon = it }
            PuiSliderRow(
                icon = null,
                label = stringResource(R.string.row_touch),
                value = ui.touch,
                enabled = ui.enabled,
                min = Cfg.MIN,
                max = Cfg.MAX,
                suffix = "dp",
                showDivider = false
            ) { ui.touch = it }
        }

        AnimatedVisibility(
            visible = hint.isNotEmpty(),
            // 高度展开 + 整体缩放一起做：卡片像“弹出来”，
            // 不会出现文字被增长的边界一条条切掉的观感。
            // 缓动全部走三次贝塞尔（非线性）：
            // 进入 (0.18, 1.35, 0.32, 1) —— 前段加速、末段过冲一点点再落定；
            // 退出 (0.45, 0, 0.9, 0.35) —— 慢起快收，收得干脆。
            enter = expandVertically(
                animationSpec = tween(ENTER_MS, easing = EnterEasing),
                expandFrom = Alignment.Top
            ) + scaleIn(
                initialScale = 0.82f,
                animationSpec = tween(ENTER_MS, easing = EnterEasing),
                transformOrigin = TransformOrigin(0.5f, 0f)
            ) + fadeIn(animationSpec = tween(ENTER_MS / 2, easing = EnterEasing)),
            exit = shrinkVertically(
                animationSpec = tween(EXIT_MS, easing = ExitEasing),
                shrinkTowards = Alignment.Top
            ) + scaleOut(
                targetScale = 0.82f,
                animationSpec = tween(EXIT_MS, easing = ExitEasing),
                transformOrigin = TransformOrigin(0.5f, 0f)
            ) + fadeOut(animationSpec = tween(EXIT_MS * 2 / 3, easing = ExitEasing))
        ) {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
            ) {
                Text(
                    lastHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }

        PuiGroup(title = stringResource(R.string.section_appearance)) {
            // 顺序按从属关系排：强制任务栏（根）→ 模糊背景 → 圆角开关 → 圆角滑块
            PuiSwitchRow(
                icon = PuiIcon.Phone,
                title = stringResource(R.string.force_title),
                subtitle = stringResource(R.string.force_summary),
                checked = ui.forcePhone,
                onChange = {
                    ui.forcePhone = it
                    if (it) ui.persistent = true   // 手机上只能常驻
                },
                showDivider = true
            )
            PuiSwitchRow(
                icon = PuiIcon.SliderVertical,
                title = stringResource(R.string.blur_title),
                subtitle = stringResource(R.string.blur_summary),
                checked = ui.blur,
                onChange = { ui.blur = it },
                showDivider = true,
                // 强制任务栏没开时，模糊和圆角都没意义 → 整组置灰
                enabled = ui.forcePhone
            )
            PuiSwitchRow(
                icon = PuiIcon.Round,
                title = stringResource(R.string.radius_dock_title),
                subtitle = stringResource(R.string.radius_card_summary),
                checked = ui.radiusOn,
                onChange = { ui.radiusOn = it },
                showDivider = true,
                enabled = ui.forcePhone && ui.blur
            )
            PuiSliderRow(
                icon = null,
                label = "",
                value = ui.radius,
                enabled = ui.forcePhone && ui.blur && ui.radiusOn,
                min = Cfg.RADIUS_MIN,
                max = Cfg.RADIUS_MAX,
                suffix = "%",
                showDivider = false
            ) { ui.radius = it }
        }

        // 手机上没有 ROM 的「桌面设置 → 任务栏」入口，但那一页可以直接拉起，
        // 里面就是「任务栏显示方式（悬浮 / 常驻）」这些开关。
        if (ui.forcePhone) {
            PuiGroup(title = null) {
                PuiNavRow(
                    iconRes = R.drawable.ic_apps,
                    title = stringResource(R.string.tb_settings_title),
                    subtitle = stringResource(R.string.tb_settings_summary),
                    showDivider = false
                ) { ui.onOpenTaskbarSettings?.invoke() }
            }
        }
    }
}

// ---------------- 页面二 ----------------

@Composable
private fun PuiPageMore(ui: UiState, scroll: androidx.compose.foundation.ScrollState, topPad: Dp) {
    ScrollEdgeHaptic(scroll)
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(start = 16.dp, end = 16.dp, top = topPad + 12.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {

        PuiGroup(title = stringResource(R.string.theme_title)) {
            PuiThemePicker(ui)
        }

        PuiGroup(title = stringResource(R.string.section_features)) {
            PuiSwitchRow(
                icon = PuiIcon.Phone,
                title = stringResource(R.string.persistent_title),
                subtitle = stringResource(R.string.persistent_summary),
                // 手机上（强制开启任务栏）没有「上滑呼出」手势通道，悬浮布局会把整条
                // 任务栏藏在屏幕外，所以强制常驻，开关跟着一起锁死。
                checked = ui.persistent || ui.forcePhone,
                onChange = { if (!ui.forcePhone) ui.persistent = it },
                showDivider = true
            )
            PuiSwitchRow(
                icon = PuiIcon.Split,
                title = stringResource(R.string.handle_title),
                subtitle = stringResource(R.string.handle_summary),
                checked = ui.hideHandle,
                onChange = { ui.hideHandle = it },
                showDivider = true
            )
            PuiSwitchRow(
                icon = PuiIcon.IconSize,
                title = stringResource(R.string.hide_icons_title),
                subtitle = stringResource(R.string.hide_icons_summary),
                checked = ui.hideIcons,
                // 立即生效：直接改 activity-alias 的启用状态，不经过「保存」
                onChange = { ui.onHideIcons?.invoke(it) },
                showDivider = true
            )
            PuiSwitchRow(
                icon = PuiIcon.Glow,
                title = stringResource(R.string.dock_glow_title),
                subtitle = stringResource(R.string.dock_glow_summary),
                checked = ui.dockGlow,
                onChange = { ui.dockGlow = it },
                showDivider = false
            )
        }

        PuiGroup(title = stringResource(R.string.section_about)) {
            PuiNavRow(
                iconRes = R.drawable.ic_github,
                title = stringResource(R.string.github_title),
                subtitle = stringResource(R.string.github_summary),
                showDivider = true
            ) { ui.onOpenGithub?.invoke() }
            PuiNavRow(
                iconRes = R.drawable.ic_update,
                title = stringResource(R.string.update_page_title),
                subtitle = ui.updateSummary,
                showDivider = false
            ) { ui.onOpenUpdate?.invoke() }
        }

        PuiGroup(title = stringResource(R.string.section_actions)) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { ui.onSaveRestart?.invoke() },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) { Text(stringResource(R.string.btn_apply)) }
                FilledTonalButton(
                    onClick = { ui.onSave?.invoke() },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) { Text(stringResource(R.string.btn_save)) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PuiGhostButton(
                        text = stringResource(R.string.btn_reset),
                        modifier = Modifier.weight(1f)
                    ) { ui.onReset?.invoke() }
                    PuiGhostButton(
                        text = stringResource(R.string.btn_stop),
                        modifier = Modifier.weight(1f)
                    ) { ui.onForceStop?.invoke() }
                }
            }
        }

        PuiGroup(title = null) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    ui.statusTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    ui.statusBody,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        ui.version,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (!ui.granted) {
                        FilledTonalButton(
                            onClick = { ui.onGrant?.invoke() },
                            shape = RoundedCornerShape(12.dp)
                        ) { Text(stringResource(R.string.btn_grant)) }
                    }
                }
            }
        }
    }
}

/**
 * 滑到最顶 / 最底时给一次触感。
 *
 * 用 `snapshotFlow` 把「是否贴边」映射成 0/1/2，再 `distinctUntilChanged`，
 * 所以只在**进入边界的那一刻**触发一次，不会每帧都震；`drop(1)` 跳过初始状态，
 * 避免刚进页面就震一下。
 *
 * 强度沿革：`GestureThresholdActivate`（太重，像长按到位的双击顿感）
 * → `SegmentFrequentTick`（轻，但 OPPO 不映射这个 API 34 常量，退化成几乎感觉不到的
 * `TEXTURE_TICK`）→ 现在用 `CLOCK_TICK`（`rememberTickHaptic()`，见 `PuiHaptics.kt`）。
 */
@Composable
private fun ScrollEdgeHaptic(scroll: androidx.compose.foundation.ScrollState) {
    val tick = rememberTickHaptic()
    LaunchedEffect(scroll) {
        snapshotFlow {
            when {
                scroll.value <= 0 -> 1
                scroll.maxValue > 0 && scroll.value >= scroll.maxValue -> 2
                else -> 0
            }
        }
            .distinctUntilChanged()
            .drop(1)
            .collect { edge ->
                if (edge != 0) {
                    tick()
                }
            }
    }
}

// ---------------- PUI 组件 ----------------

@Composable
private fun PuiPageTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.displaySmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
    )
}

/** PUI 的分组：灰色小标题 + 一张白卡，卡内各行之间由调用方插分隔线。 */
@Composable
private fun PuiGroup(
    title: String?,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.fillMaxWidth()) {
        if (!title.isNullOrEmpty()) {
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, bottom = 8.dp)
            )
        }
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
        ) {
            Column { content() }
        }
    }
}

@Composable
private fun PuiRowIcon(icon: PuiIcon, modifier: Modifier = Modifier) {
    PuiIconView(icon = icon, modifier = modifier.size(24.dp))
}

@Composable
private fun PuiDivider(startIndent: Dp = 54.dp) {
    HorizontalDivider(
        modifier = Modifier.padding(start = startIndent),
        thickness = 0.8.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
    )
}

/** 可点的一行（不是开关）：左边图标、中间标题 + 副标题、右边箭头。 */
@Composable
private fun PuiNavRow(
    iconRes: Int,
    title: String,
    subtitle: String,
    showDivider: Boolean,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                    onClick()
                }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PuiNavIcon(iconRes)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            PuiChevron(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
        }
        if (showDivider) PuiDivider()
    }
}

/**
 * 导航行左侧的图标。
 *
 * 走矢量图而不是 `PuiIcon` 的 Canvas 双色画法：GitHub 的猫头本身就是一整块实心轮廓，
 * 拆成「主形 + 辅助形」反而认不出来。颜色仍取壁纸主色，和旁边的双色图标同一个色系。
 */
@Composable
private fun PuiNavIcon(iconRes: Int) {
    val wallpaper = LocalWallpaperAccent.current
    val color = wallpaper.takeIf { it != Color.Unspecified } ?: MaterialTheme.colorScheme.primary
    Icon(
        painter = painterResource(iconRes),
        contentDescription = null,
        tint = color,
        modifier = Modifier.size(24.dp)
    )
}

/** 行尾的小箭头：一笔描边折线，圆头。 */
@Composable
private fun PuiChevron(color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.36f, h * 0.28f)
            lineTo(w * 0.62f, h * 0.5f)
            lineTo(w * 0.36f, h * 0.72f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = w * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun PuiSwitchRow(
    icon: PuiIcon?,
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    showDivider: Boolean,
    /** 置灰时整行变淡、开关不可点（`PuiSwitch` 内部已经会拦掉点击和触感）。 */
    enabled: Boolean = true
) {
    val dim = if (enabled) 1f else 0.45f
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                PuiRowIcon(icon, Modifier.alpha(dim))
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = dim)
                )
                if (subtitle.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = dim)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            PuiSwitch(checked = checked, onChange = onChange, enabled = enabled)
        }
        if (showDivider) PuiDivider(if (icon == null) 16.dp else 54.dp)
    }
}

@Composable
private fun PuiSliderRow(
    icon: PuiIcon?,
    label: String,
    value: Int,
    enabled: Boolean,
    min: Int,
    max: Int,
    suffix: String,
    showDivider: Boolean,
    step: Int = 10,
    onChange: (Int) -> Unit
) {
    val accent by animateColorAsState(
        targetValue = if (enabled) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "pui-slider-accent"
    )
    Column {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    PuiRowIcon(icon)
                    Spacer(Modifier.width(14.dp))
                }
                Text(
                    label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "$value $suffix",
                    style = MaterialTheme.typography.titleMedium,
                    color = accent
                )
            }
            PuiSlider(
                value = value.toFloat(),
                onValueChange = { onChange(it.roundToInt().coerceIn(min, max)) },
                valueRange = min.toFloat()..max.toFloat(),
                enabled = enabled,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        if (showDivider) PuiDivider(if (icon == null) 16.dp else 54.dp)
    }
}

@Composable
private fun PuiGhostButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(46.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** PUI 的主题选择：两行列表，选中行右侧显示绿色勾。 */
@Composable
private fun PuiThemePicker(ui: UiState) {
    Column {
        PuiThemeRow(
            ui = ui,
            label = stringResource(R.string.theme_expressive),
            selected = ui.theme == AppThemeStyle.EXPRESSIVE,
            swatch = listOf(
                MaterialTheme.colorScheme.primary,
                MaterialTheme.colorScheme.tertiaryContainer,
                MaterialTheme.colorScheme.surfaceContainerHigh
            ),
            showDivider = true
        ) { ui.theme = AppThemeStyle.EXPRESSIVE }
        PuiThemeRow(
            ui = ui,
            label = stringResource(R.string.theme_pui),
            selected = ui.theme == AppThemeStyle.PUI,
            swatch = listOf(
                androidx.compose.ui.graphics.Color(0xFF00A05A),
                androidx.compose.ui.graphics.Color(0xFFC4EFDB),
                androidx.compose.ui.graphics.Color(0xFFFFFFFF)
            ),
            showDivider = false
        ) { ui.theme = AppThemeStyle.PUI }
    }
}

@Composable
private fun PuiThemeRow(
    ui: UiState,
    label: String,
    selected: Boolean,
    swatch: List<androidx.compose.ui.graphics.Color>,
    showDivider: Boolean,
    onClick: () -> Unit
) {
    Column {
        var center by remember { mutableStateOf(Offset.Zero) }
        val haptic = LocalHapticFeedback.current
        Row(
            Modifier
                .fillMaxWidth()
                .onGloballyPositioned { center = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f) }
                .clickable {
                    // 只在真的换主题时震：点已选中的那行不会触发展开动画，震一下反而莫名其妙。
                    // 用 ContextClick（一次干脆的「选中」点击），比开关的 ToggleOn 更贴「单选」语义。
                    if (!selected) {
                        haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                    }
                    ui.themeRevealOrigin = center
                    onClick()
                }
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                swatch.forEach { c ->
                    Box(
                        Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(c)
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Text(
                label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                PuiIconView(
                    icon = PuiIcon.Selected,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        if (showDivider) PuiDivider()
    }
}

@Composable
private fun PuiPreview(ui: UiState) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.padding(16.dp)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(160.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(scheme.surfaceContainerHighest)
        ) {
            val w = size.width
            val h = size.height
            val unit = h / 160f
            val barH = ui.height * unit
            val iconD = ui.icon * unit
            val touchD = ui.touch * unit
            val barTop = h - barH - 8f * unit
            val r = barH / 2f
            // 左右各留 10dp，胶囊两端不贴画布边缘
            val inset = 10.dp.toPx()
            val barW = (w - inset * 2).coerceAtLeast(1f)

            drawRoundRect(
                color = scheme.surfaceContainerLowest,
                topLeft = Offset(inset, barTop),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(r, r)
            )
            val count = 4
            val gap = barW / (count + 1)
            for (i in 0 until count) {
                val cx = inset + gap * (i + 1)
                val cy = barTop + barH / 2f
                drawCircle(
                    color = scheme.primary.copy(alpha = 0.85f),
                    radius = iconD / 2f,
                    center = Offset(cx, cy)
                )
                if (i == 1) {
                    drawRoundRect(
                        color = scheme.primary,
                        topLeft = Offset(cx - touchD / 2f, cy - touchD / 2f),
                        size = Size(touchD, touchD),
                        cornerRadius = CornerRadius(touchD * 0.28f, touchD * 0.28f),
                        style = Stroke(
                            width = 1.5f * unit,
                            pathEffect = PathEffect.dashPathEffect(
                                floatArrayOf(6f * unit, 5f * unit)
                            )
                        )
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.preview_summary),
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant
        )
    }
}

// ---------------- PUI 底部导航 ----------------
// 悬浮栏本体在 PuiFloatingNavBar.kt：单层毛玻璃（模糊由它自己画在变形层里），
// 弹跳作用在整条栏上，上下左右都能被手指拉伸。这里只负责摆放和接线。

// ---------------- 工具 ----------------

@Composable
private fun buildHintText(ui: UiState): String {
    if (!ui.enabled) return ""
    val sb = StringBuilder()
    if (ui.touch < ui.icon) sb.append(stringResource(R.string.hint_touch_lt_icon)).append('\n')
    if (ui.touch > ui.height) sb.append(stringResource(R.string.hint_touch_gt_height)).append('\n')
    if (ui.icon > ui.height) sb.append(stringResource(R.string.hint_icon_gt_height)).append('\n')
    return sb.toString().trim()
}
