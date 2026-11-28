package com.panl.hook.padtaskbar

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.hypot

/**
 * 界面入口：两套主题是**两套独立实现**，各自有完整的布局与组件，不共用骨架。
 *
 * - [ExpressiveApp]：Material 3 Expressive —— 大标题、tonal 卡片、一项一张卡、胶囊按钮、图标横排底栏；
 * - [PuiApp]：PUI —— 分组卡片 + 行内分隔线、线性图标、矩形按钮、图标竖排底栏。
 *
 * 切换主题时做**从点击处圆形展开**的过渡：底层保留旧主题，顶层把新主题裁成一个不断变大的圆，
 * 圆心就是用户在主题选项上点的位置（[UiState.themeRevealOrigin]）。
 */
@Composable
fun PadTaskbarApp(ui: UiState) {
    var shown by remember { mutableStateOf(ui.theme) }   // 正在展开 / 已展示的主题
    var base by remember { mutableStateOf(ui.theme) }    // 底层的旧主题
    var radius by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(ui.theme) {
        if (ui.theme == shown) return@LaunchedEffect
        base = shown
        shown = ui.theme
        origin = ui.themeRevealOrigin
        val maxR = maxRevealRadius(origin, boxSize)
        radius = 0f
        animate(
            initialValue = 0f,
            targetValue = maxR,
            animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
        ) { value, _ -> radius = value }
        base = shown
        radius = Float.MAX_VALUE
    }

    Box(Modifier.fillMaxSize().onSizeChanged { boxSize = it }) {
        // 底层：旧主题（动画期间静止不动）
        ThemeLayer(base) { Screen(base, ui) }

        // 顶层：新主题，裁成以点击点为圆心的圆，半径 0 → 覆盖全屏
        if (radius < Float.MAX_VALUE / 2f) {
            ThemeLayer(shown, Modifier.fillMaxSize().clip(CircleReveal(origin, radius))) {
                Screen(shown, ui)
            }
        }
    }
}

@Composable
private fun ThemeLayer(style: AppThemeStyle, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AppTheme(style) {
        Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            content()
        }
    }
}

@Composable
private fun Screen(style: AppThemeStyle, ui: UiState) {
    when (style) {
        AppThemeStyle.EXPRESSIVE -> ExpressiveApp(ui)
        AppThemeStyle.PUI -> PuiApp(ui)
    }
}

/** 圆形展开用的 Shape：以 [center] 为圆心、[radius] 为半径的圆。 */
private class CircleReveal(private val center: Offset, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(Path().apply { addOval(Rect(center = center, radius = radius)) })
}

/** 从 [origin] 到四个角的最远距离 —— 圆扩到这个半径就覆盖全屏了。 */
private fun maxRevealRadius(origin: Offset, size: IntSize): Float {
    if (size.width == 0 || size.height == 0) return 0f
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    return maxOf(
        hypot(origin.x, origin.y),
        hypot(w - origin.x, origin.y),
        hypot(origin.x, h - origin.y),
        hypot(w - origin.x, h - origin.y)
    )
}
