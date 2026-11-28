package com.panl.hook.padtaskbar

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 内置两套视觉风格。 */
enum class AppThemeStyle(val key: Int) {
    /** Material 3 Expressive：动态取色、大圆角、大字阶。 */
    EXPRESSIVE(0),

    /** PUI：浅灰底 + 纯白卡片、OPPO 绿主色、克制的字阶。 */
    PUI(1);

    companion object {
        fun fromKey(k: Int): AppThemeStyle = entries.firstOrNull { it.key == k } ?: EXPRESSIVE
    }
}

/** 当前是不是 PUI 风格；组件用它做少量分支（卡片底色、导航栏等）。 */
val LocalPui = staticCompositionLocalOf { false }

/**
 * 壁纸取色（系统动态主色）。
 *
 * PUI 主题本身用固定的绿色调色板，但图标要「跟随壁纸颜色」，
 * 所以单独把 `dynamicLight/DarkColorScheme().primary` 透出来给 [PuiIconView] 用。
 * 系统不支持动态取色时退回 `Color.Unspecified`，调用方再用 `colorScheme.primary` 兜底。
 */
val LocalWallpaperAccent = staticCompositionLocalOf { Color.Unspecified }

// ---------------- 字阶 ----------------

/** Material 3 Expressive：更大更粗、字距更紧。 */
internal val ExpressiveTypography = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 40.sp, lineHeight = 46.sp, letterSpacing = (-1).sp
    ),
    headlineLarge = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.5).sp
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 24.sp
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp)
)

/** PUI：标题更克制（不像 Expressive 那么夸张），行高略紧。 */
internal val PuiTypography = Typography(
    displaySmall = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 36.sp, letterSpacing = 0.sp
    ),
    headlineLarge = TextStyle(
        fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp
    ),
    headlineSmall = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 19.sp
    ),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp)
)

// ---------------- 形状 ----------------

internal val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

/** PUI 的卡片圆角比 Expressive 小一档（24dp），更接近 ColorOS 的观感。 */
internal val PuiShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

// ---------------- 配色 ----------------

private val PuiGreen = Color(0xFF00A05A)

private val PuiLight = lightColorScheme(
    primary = PuiGreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC4EFDB),
    onPrimaryContainer = Color(0xFF00391C),
    secondary = Color(0xFF4E6355),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3E8D9),
    onSecondaryContainer = Color(0xFF0B1F14),
    tertiary = Color(0xFF3D6373),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFC1E8FB),
    onTertiaryContainer = Color(0xFF001F29),
    background = Color(0xFFF6F8F7),
    onBackground = Color(0xFF191C1A),
    surface = Color(0xFFF6F8F7),
    onSurface = Color(0xFF191C1A),
    surfaceVariant = Color(0xFFDCE5DD),
    onSurfaceVariant = Color(0xFF404943),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFE9EEE9),
    outline = Color(0xFF707A73),
    outlineVariant = Color(0xFFDDE4DE),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

private val PuiDark = darkColorScheme(
    primary = Color(0xFF5ADB9A),
    onPrimary = Color(0xFF003920),
    primaryContainer = Color(0xFF00522F),
    onPrimaryContainer = Color(0xFF77F8B4),
    secondary = Color(0xFFB7CCBC),
    onSecondary = Color(0xFF23342A),
    secondaryContainer = Color(0xFF394B3F),
    onSecondaryContainer = Color(0xFFD3E8D9),
    tertiary = Color(0xFFA5CCDD),
    onTertiary = Color(0xFF073543),
    tertiaryContainer = Color(0xFF244C5B),
    onTertiaryContainer = Color(0xFFC1E8FB),
    // PUI 暗色：背景纯黑，卡片 #1A1A1A
    background = Color(0xFF000000),
    onBackground = Color(0xFFE1E3E0),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFE1E3E0),
    surfaceVariant = Color(0xFF404943),
    onSurfaceVariant = Color(0xFFBFC9C1),
    surfaceContainerLowest = Color(0xFF1A1A1A),
    surfaceContainerLow = Color(0xFF1A1A1A),
    surfaceContainer = Color(0xFF1A1A1A),
    surfaceContainerHigh = Color(0xFF1A1A1A),
    surfaceContainerHighest = Color(0xFF262626),
    outline = Color(0xFF899389),
    outlineVariant = Color(0xFF3F4943),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6)
)

/** 主题入口：按风格给 MaterialTheme 灌不同的配色 / 字阶 / 形状。 */
@Composable
fun AppTheme(style: AppThemeStyle, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val dark = isSystemInDarkTheme()

    val scheme: ColorScheme = when (style) {
        AppThemeStyle.PUI -> if (dark) PuiDark else PuiLight
        AppThemeStyle.EXPRESSIVE ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
            } else {
                if (dark) darkColorScheme() else lightColorScheme()
            }
    }

    val pui = style == AppThemeStyle.PUI
    // 图标用的壁纸主色：跟主题风格无关，一律取系统的动态取色
    val wallpaperAccent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (dark) dynamicDarkColorScheme(ctx).primary else dynamicLightColorScheme(ctx).primary
        } else {
            scheme.primary
        }
    CompositionLocalProvider(
        LocalPui provides pui,
        LocalWallpaperAccent provides wallpaperAccent
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = if (pui) PuiTypography else ExpressiveTypography,
            shapes = if (pui) PuiShapes else ExpressiveShapes,
            content = content
        )
    }
}
