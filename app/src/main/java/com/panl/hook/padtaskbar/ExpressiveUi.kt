package com.panl.hook.padtaskbar

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.unit.toIntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.Typography
import androidx.compose.material3.Shapes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 提示卡进出动画：非线性缓动常量。 */
private const val ENTER_MS = 360
private const val EXIT_MS = 240
private val EnterEasing = androidx.compose.animation.core.CubicBezierEasing(0.18f, 1.35f, 0.32f, 1f)
private val ExitEasing = androidx.compose.animation.core.CubicBezierEasing(0.45f, 0f, 0.9f, 0.35f)

/** Material 3 Expressive 版界面：大标题、tonal 卡片、胶囊按钮、每项一张卡。 */
@Composable
fun ExpressiveApp(ui: UiState) {
    ExpressiveContent(ui)
}

@Composable
private fun ExpressiveContent(ui: UiState) {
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

    // 每页各自的滚动状态（内容区各自滚动）
    val scrollA = rememberScrollState()
    val scrollB = rememberScrollState()

    val statusBarDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // 模糊区域高度 = 状态栏 + 56dp
    val blurH = rememberPuiTopBlurHeight()

    Box(Modifier.fillMaxSize()) {
        // 顶部渐变模糊：内容照常绘制，另叠一层「顶部一条 + 上实下虚」的模糊副本
        // 顶部渐变模糊：AGSL 逐像素，越靠顶越糊
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .progressiveTopBlur(blurH)
        ) { page ->
            if (page == 0) PageSize(ui, scrollA, blurH) else PageMore(ui, scrollB, blurH)
        }

        // 顶部渐隐遮罩
        PuiTopFade(height = blurH, topAlpha = 0.45f)

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 108.dp)
        )

        NavBar(
            selected = pagerState.currentPage,
            onSelect = { scope.launch { pagerState.animateScrollToPage(it) } },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
        )
    }
}

// ---------------- 页面一：尺寸与圆角 ----------------

@Composable
private fun PageSize(ui: UiState, scroll: ScrollState, topPad: Dp) {
    val hint = buildHint(ui)
    // 收起时 hint 已经变空，用最后一次非空文案撑住，避免退场动画里出现空卡片
    var lastHint by remember { mutableStateOf(hint) }
    LaunchedEffect(hint) { if (hint.isNotEmpty()) lastHint = hint }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(start = 20.dp, end = 20.dp, top = topPad + 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PageTitle(stringResource(R.string.page_size))

        PreviewCard(ui)
        PreviewSummary()

        SwitchCard(
            title = stringResource(R.string.enable_title),
            summary = stringResource(R.string.enable_summary),
            checked = ui.enabled,
            onChange = { ui.enabled = it },
            icon = R.drawable.ic_check
        )
        SectionCard(title = stringResource(R.string.sizes_title), summary = stringResource(R.string.sizes_summary)) {
            SizeSlider(
                stringResource(R.string.row_height), ui.height, ui.enabled, Cfg.MIN, Cfg.MAX,
                icon = R.drawable.ic_height
            ) { ui.height = it }
            SizeSlider(
                stringResource(R.string.row_icon), ui.icon, ui.enabled, Cfg.MIN, Cfg.MAX,
                icon = R.drawable.ic_apps
            ) { ui.icon = it }
            SizeSlider(
                stringResource(R.string.row_touch), ui.touch, ui.enabled, Cfg.MIN, Cfg.MAX,
                icon = R.drawable.ic_touch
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
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    lastHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(20.dp)
                )
            }
        }

        // 顺序按从属关系排：强制任务栏（根开关）→ 模糊 → 圆角开关 → 圆角滑块。
        // 根开关没开时，后面三行全部置灰（与 PUI 外观卡一致）。
        SectionCard(title = stringResource(R.string.section_appearance), summary = null) {
            ExpSwitchRow(
                icon = R.drawable.ic_apps,
                title = stringResource(R.string.force_title),
                summary = stringResource(R.string.force_summary),
                checked = ui.forcePhone,
                onChange = {
                    ui.forcePhone = it
                    if (it) ui.persistent = true   // 手机上只能常驻，见「常驻任务栏」那条
                }
            )
            Spacer(Modifier.height(16.dp))
            ExpSwitchRow(
                icon = R.drawable.ic_info,
                title = stringResource(R.string.blur_title),
                summary = stringResource(R.string.blur_summary),
                checked = ui.blur,
                onChange = { ui.blur = it },
                enabled = ui.forcePhone
            )
            Spacer(Modifier.height(16.dp))
            ExpSwitchRow(
                icon = R.drawable.ic_apps,
                title = stringResource(R.string.radius_dock_title),
                summary = stringResource(R.string.radius_card_summary),
                checked = ui.radiusOn,
                onChange = { ui.radiusOn = it },
                enabled = ui.forcePhone && ui.blur
            )
            Spacer(Modifier.height(8.dp))
            PercentSlider(
                value = ui.radius,
                enabled = ui.forcePhone && ui.blur && ui.radiusOn,
                min = Cfg.RADIUS_MIN,
                max = Cfg.RADIUS_MAX
            ) { ui.radius = it }
        }

        // 手机上 ROM 不会在「桌面设置」里给出任务栏入口，但那一页本身是可以直接打开的：
        // 里面正好有「任务栏显示方式（悬浮 / 常驻）」这些开关，用户就是在这儿找它的。
        if (ui.forcePhone) {
            NavCard(
                icon = R.drawable.ic_apps,
                title = stringResource(R.string.tb_settings_title),
                summary = stringResource(R.string.tb_settings_summary)
            ) { ui.onOpenTaskbarSettings?.invoke() }
        }
    }
}

// ---------------- 页面二：其他设置 ----------------

@Composable
private fun PageMore(ui: UiState, scroll: ScrollState, topPad: Dp) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(start = 20.dp, end = 20.dp, top = topPad + 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PageTitle(stringResource(R.string.page_more))

        ThemeCard(ui)

        // 「手机强制开启任务栏」「桌面 Dock 栏模糊背景」已挪到尺寸页的外观卡（2.67）
        SwitchCard(
            title = stringResource(R.string.persistent_title),
            summary = stringResource(R.string.persistent_summary),
            // 手机上（强制开启任务栏）没有 ROM 的「上滑呼出」手势通道，悬浮布局会把
            // 整条任务栏藏在屏幕外，所以强制走常驻。这里让开关跟着一起锁死，别让人设了没效果。
            checked = ui.persistent || ui.forcePhone,
            onChange = { if (!ui.forcePhone) ui.persistent = it },
            icon = R.drawable.ic_apps
        )
        SwitchCard(
            title = stringResource(R.string.handle_title),
            summary = stringResource(R.string.handle_summary),
            checked = ui.hideHandle,
            onChange = { ui.hideHandle = it },
            icon = R.drawable.ic_touch
        )
        SwitchCard(
            title = stringResource(R.string.hide_icons_title),
            summary = stringResource(R.string.hide_icons_summary),
            checked = ui.hideIcons,
            // 立即生效：直接改 activity-alias 的启用状态，不经过「保存」
            onChange = { ui.onHideIcons?.invoke(it) },
            icon = R.drawable.ic_apps
        )
        SwitchCard(
            title = stringResource(R.string.dock_glow_title),
            summary = stringResource(R.string.dock_glow_summary),
            checked = ui.dockGlow,
            onChange = { ui.dockGlow = it },
            icon = R.drawable.ic_touch
        )

        SectionHeader(stringResource(R.string.section_about))
        NavCard(
            icon = R.drawable.ic_github,
            title = stringResource(R.string.github_title),
            summary = stringResource(R.string.github_summary)
        ) { ui.onOpenGithub?.invoke() }
        NavCard(
            icon = R.drawable.ic_update,
            title = stringResource(R.string.update_page_title),
            summary = ui.updateSummary
        ) { ui.onOpenUpdate?.invoke() }

        SectionCard(title = null, summary = null) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Expressive 的主操作：整宽胶囊按钮，56dp 高
                Button(
                    onClick = { ui.onSaveRestart?.invoke() },
                    shape = CircleShape,
                    contentPadding = PaddingValues(vertical = 16.dp),
                    modifier = Modifier.fillMaxWidth().height(56.dp)
                ) { Text(stringResource(R.string.btn_apply)) }
                FilledTonalButton(
                    onClick = { ui.onSave?.invoke() },
                    shape = CircleShape,
                    contentPadding = PaddingValues(vertical = 16.dp),
                    modifier = Modifier.fillMaxWidth().height(56.dp)
                ) { Text(stringResource(R.string.btn_save)) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { ui.onReset?.invoke() },
                        shape = CircleShape,
                        contentPadding = PaddingValues(vertical = 14.dp),
                        modifier = Modifier.weight(1f).height(52.dp)
                    ) { Text(stringResource(R.string.btn_reset)) }
                    OutlinedButton(
                        onClick = { ui.onForceStop?.invoke() },
                        shape = CircleShape,
                        contentPadding = PaddingValues(vertical = 14.dp),
                        modifier = Modifier.weight(1f).height(52.dp)
                    ) { Text(stringResource(R.string.btn_stop)) }
                }
            }
        }

        SectionCard(title = ui.statusTitle, summary = ui.statusBody) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    ui.version,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (!ui.granted) {
                    FilledTonalButton(onClick = { ui.onGrant?.invoke() }) {
                        Text(stringResource(R.string.btn_grant))
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeCard(ui: UiState) {
    val scheme = MaterialTheme.colorScheme
    SectionCard(
        title = stringResource(R.string.theme_title),
        summary = stringResource(R.string.theme_summary)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ThemeOption(
                ui = ui,
                label = stringResource(R.string.theme_expressive),
                selected = ui.theme == AppThemeStyle.EXPRESSIVE,
                swatch = listOf(scheme.primary, scheme.tertiaryContainer, scheme.surfaceContainerHigh),
                modifier = Modifier.weight(1f)
            ) { ui.theme = AppThemeStyle.EXPRESSIVE }
            ThemeOption(
                ui = ui,
                label = stringResource(R.string.theme_pui),
                selected = ui.theme == AppThemeStyle.PUI,
                swatch = listOf(Color(0xFF00A05A), Color(0xFFC4EFDB), Color(0xFFFFFFFF)),
                modifier = Modifier.weight(1f)
            ) { ui.theme = AppThemeStyle.PUI }
        }
    }
}

@Composable
private fun ThemeOption(
    ui: UiState,
    label: String,
    selected: Boolean,
    swatch: List<Color>,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var center by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val haptic = LocalHapticFeedback.current
    Column(
        modifier
            .onGloballyPositioned { center = it.positionInRoot() + androidx.compose.ui.geometry.Offset(it.size.width / 2f, it.size.height / 2f) }
            .clip(MaterialTheme.shapes.large)
            .background(if (selected) scheme.secondaryContainer else scheme.surfaceContainerHighest)
            .clickable {
                // 与 PUI 的 PuiThemeRow 保持一致：只在真的换主题时震一次。
                // 点已选中的那张卡不会触发展开动画，震一下反而莫名其妙。
                if (!selected) {
                    haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                }
                ui.themeRevealOrigin = center
                onClick()
            }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            swatch.forEach { c ->
                Box(
                    Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(c)
                )
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant
        )
    }
}

@Composable
private fun buildHint(ui: UiState): String {
    if (!ui.enabled) return ""
    val sb = StringBuilder()
    if (ui.touch < ui.icon) sb.append(stringResource(R.string.hint_touch_lt_icon)).append('\n')
    if (ui.touch > ui.height) sb.append(stringResource(R.string.hint_touch_gt_height)).append('\n')
    if (ui.icon > ui.height) sb.append(stringResource(R.string.hint_icon_gt_height)).append('\n')
    return sb.toString().trim()
}

// ---------------- 通用组件 ----------------

/** PUI 式的分组小标题：灰色小字，位于卡片组上方。 */
@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 2.dp)
    )
}

/** 行内图标：40dp 圆角方形容器 + 22dp 图标。 */
@Composable
private fun RowIcon(res: Int, alpha: Float = 1f) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(40.dp)
            .alpha(alpha)
            .clip(MaterialTheme.shapes.small)
            .background(scheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(res),
            contentDescription = null,
            tint = scheme.onPrimaryContainer,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun PageTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.displaySmall,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp)
    )
}

@Composable
private fun SectionCard(
    title: String?,
    summary: String?,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(24.dp)) {
            if (!title.isNullOrEmpty()) {
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            if (!summary.isNullOrEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!title.isNullOrEmpty() || !summary.isNullOrEmpty()) Spacer(Modifier.height(16.dp))
            content()
        }
    }
}

@Composable
private fun SwitchCard(
    title: String,
    summary: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    icon: Int? = null
) {
    val scheme = MaterialTheme.colorScheme
    val pui = LocalPui.current
    // Expressive 用色块表达「开启」；PUI 保持白卡，只靠开关本身的绿色
    val container by animateColorAsState(
        targetValue = if (checked && !pui) scheme.secondaryContainer else scheme.surfaceContainerHigh,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 600f),
        label = "switch-card-bg"
    )
    val onContainer = if (checked && !pui) scheme.onSecondaryContainer else scheme.onSurface
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = container),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                RowIcon(icon)
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = onContainer)
                Spacer(Modifier.height(4.dp))
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (checked && !pui) scheme.onSecondaryContainer.copy(alpha = 0.8f)
                    else scheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(16.dp))
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}

/** 可点的一整张卡（不是开关）：图标 + 标题 + 副标题 + 右侧箭头。 */
@Composable
private fun NavCard(
    icon: Int,
    title: String,
    summary: String,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerHigh),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RowIcon(icon)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                Spacer(Modifier.height(4.dp))
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(12.dp))
            NavChevron(scheme.onSurfaceVariant.copy(alpha = 0.5f))
        }
    }
}

/** 卡尾的小箭头：一笔描边折线，圆头。 */
@Composable
private fun NavChevron(color: Color) {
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

/**
 * 外观卡里的一行开关：图标 + 标题（可带副标题）+ 开关。
 *
 * 和 `SwitchCard` 的区别：`SwitchCard` 是一整张卡（开启时卡面变色），
 * 这个只是卡内的一行，用于「多个开关归到同一张卡」的场景。
 *
 * `enabled = false` 时图标与文字降到 alpha 0.45、`Switch` 走系统禁用态 ——
 * 和 PUI 的 `PuiSwitchRow` 行为一致：**只联动 UI，不改状态**。
 */
@Composable
private fun ExpSwitchRow(
    icon: Int,
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    summary: String? = null,
    enabled: Boolean = true
) {
    val dim = if (enabled) 1f else 0.45f
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RowIcon(icon, alpha = dim)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface.copy(alpha = dim)
            )
            if (!summary.isNullOrEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant.copy(alpha = dim)
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun SizeSlider(
    label: String,
    value: Int,
    enabled: Boolean,
    min: Int,
    max: Int,
    icon: Int? = null,
    onChange: (Int) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                RowIcon(icon)
                Spacer(Modifier.width(14.dp))
            }
            Text(
                label,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f)
            )
            ValueChip("$value dp", enabled)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt().coerceIn(min, max)) },
            valueRange = min.toFloat()..max.toFloat(),
            enabled = enabled
        )
    }
}

@Composable
private fun PercentSlider(
    value: Int,
    enabled: Boolean,
    min: Int,
    max: Int,
    onChange: (Int) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            ValueChip(if (enabled) "$value%" else stringResource(R.string.radius_original), enabled)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt().coerceIn(min, max)) },
            valueRange = min.toFloat()..max.toFloat(),
            enabled = enabled
        )
    }
}

@Composable
private fun ValueChip(text: String, enabled: Boolean) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(
                if (enabled) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHighest
            )
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSecondaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ---------------- 预览 ----------------

@Composable
private fun PreviewCard(ui: UiState, showTitle: Boolean = true) {
    val surface = MaterialTheme.colorScheme.surfaceContainerHighest
    val barColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val iconColor = MaterialTheme.colorScheme.primary
    val touchColor = MaterialTheme.colorScheme.tertiary
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(20.dp)) {
            if (showTitle) {
                Text(
                    stringResource(R.string.preview_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(12.dp))
            }
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(surface)
            ) {
                val w = size.width
                val h = size.height
                // 100dp 约占画布高度的 62%，留出上下余量
                val unit = h / 160f
                val barH = ui.height * unit
                val iconD = ui.icon * unit
                val touchD = ui.touch * unit
                val barTop = h - barH - 8f * unit
                val r = barH / 2f

                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(0f, barTop),
                    size = Size(w, barH),
                    cornerRadius = CornerRadius(r, r)
                )

                val count = 4
                val gap = w / (count + 1)
                for (i in 0 until count) {
                    val cx = gap * (i + 1)
                    val cy = barTop + barH / 2f
                    drawCircle(
                        color = iconColor.copy(alpha = 0.85f),
                        radius = iconD / 2f,
                        center = Offset(cx, cy)
                    )
                    if (i == 1) {
                        // 触控区示意（虚线）
                        drawRoundRect(
                            color = touchColor,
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
        }
    }
}

@Composable
private fun PreviewSummary() {
    Text(
        stringResource(R.string.preview_summary),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

// ---------------- 液态玻璃底栏 ----------------

/**
 * 参考 AndroidLiquidGlass 的 LiquidBottomTabs：胶囊容器 + 40% 半透明底 + 镜面高光描边，
 * 选中项是一块会滑动的玻璃胶囊，图标文字用强调色。
 */
/**
 * Material 3 Expressive 风格的底部导航栏。
 *
 * - 容器：`surfaceContainer` + 胶囊圆角 + 3dp elevation（**不用玻璃、不做模糊**）；
 * - 选中指示块：`secondaryContainer` 胶囊，位移走 `MotionScheme.expressive` 的空间动效（弹簧）；
 * - 选中项图标 / 文字用 `onSecondaryContainer`，未选中用 `onSurfaceVariant`。
 */
@Composable
private fun NavBar(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    // 悬浮栏：小尺寸胶囊（220×56dp），不再是通栏
    val pos by animateFloatAsState(
        targetValue = selected.toFloat(),
        // 阻尼 0.85：几乎不过冲，指示块不会滑出胶囊边界；刚度 520 保持跟手
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 520f),
        label = "nav-indicator"
    )

    BoxWithConstraints(
        modifier
            .width(220.dp)
            .height(56.dp)
            .shadow(3.dp, CircleShape)
            .background(scheme.surfaceContainer, CircleShape)
    ) {
        val tabW = maxWidth / 2
        // 指示块：始终被夹在 [0, 1]，再加一层兜底，任何情况下都不会越界
        val clamped = pos.coerceIn(0f, 1f)
        Box(
            Modifier
                .offset {
                    IntOffset(
                        (clamped * tabW.toPx()).roundToInt() + 5.dp.roundToPx(),
                        5.dp.roundToPx()
                    )
                }
                .width(tabW - 10.dp)
                .height(46.dp)
                .background(scheme.secondaryContainer, CircleShape)
        )

        Row(Modifier.fillMaxSize()) {
            TabItem(
                index = 0,
                label = stringResource(R.string.tab_size),
                selected = selected == 0,
                accent = scheme.onSecondaryContainer,
                normal = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                onClick = { onSelect(0) }
            )
            TabItem(
                index = 1,
                label = stringResource(R.string.tab_more),
                selected = selected == 1,
                accent = scheme.onSecondaryContainer,
                normal = scheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                onClick = { onSelect(1) }
            )
        }
    }
}

@Composable
private fun TabItem(
    index: Int,
    label: String,
    selected: Boolean,
    accent: Color,
    normal: Color,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val tint = if (selected) accent else normal
    Box(
        modifier
            .fillMaxSize()
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(18.dp)) {
                val c = tint
                if (index == 0) {
                    // 三根不同长度的圆角横条
                    val heights = floatArrayOf(0.22f, 0.22f, 0.22f)
                    val widths = floatArrayOf(1f, 0.72f, 0.46f)
                    var y = size.height * 0.24f
                    for (i in 0..2) {
                        val hh = size.height * heights[i] * 0.62f
                        drawRoundRect(
                            color = c,
                            topLeft = Offset(0f, y),
                            size = Size(size.width * widths[i], hh),
                            cornerRadius = CornerRadius(hh / 2f, hh / 2f)
                        )
                        y += hh + size.height * 0.12f
                    }
                } else {
                    // 2×2 圆角方块
                    val s = size.width * 0.38f
                    val gap = size.width * 0.24f
                    for (row in 0..1) {
                        for (col in 0..1) {
                            drawRoundRect(
                                color = c,
                                topLeft = Offset(col * (s + gap), row * (s + gap)),
                                size = Size(s, s),
                                cornerRadius = CornerRadius(s * 0.3f, s * 0.3f)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = tint
            )
        }
    }
}
