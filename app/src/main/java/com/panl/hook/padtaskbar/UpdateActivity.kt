package com.panl.hook.padtaskbar

import android.app.DownloadManager
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * 页面状态。Compose 直接读这些 snapshot state 重组，Activity 负责写入。
 *
 * 放在文件顶层（private）而不是 Activity 内部：`UpdateScreen` 等 composable 也在本文件，
 * 嵌套 private 类只对 Activity 自己可见，顶层 private 才对整个文件可见。
 */
private class UpdatePageState {
    var current by mutableStateOf("")
    /** 远端最新版本号；null = 还没查过 / 查失败。 */
    var latest by mutableStateOf<String?>(null)
    var checking by mutableStateOf(false)
    /** 失败原因；非 null 时状态显示「检查失败」，正文里给出原因。 */
    var failed by mutableStateOf<String?>(null)
    var notes by mutableStateOf("")
    var apkUrl by mutableStateOf<String?>(null)
    var pageUrl by mutableStateOf("https://github.com/sakurakingfifth-debug/PadTaskbarMod/releases")
    /** 远端版本比本机新。 */
    var hasNew by mutableStateOf(false)
}

/**
 * 「软件更新」独立页。
 *
 * 和设置页分开是刻意的：检查更新要发网络请求、还要展示一大段 Release 正文，
 * 塞进设置页的列表里会让本来就长的「其他」页更难滚；而且它自己有一组底部操作按钮，
 * 摆成独立页比弹窗更接近这个应用中「设置 → 软件更新」的习惯。
 *
 * 打开就自动查一次，之后可以点「检查更新」重查。状态全部留在本页，
 * 关掉页面不做缓存 —— 版本这种东西每次打开都应该是最新的。
 */
class UpdateActivity : ComponentActivity() {

    private val st = UpdatePageState()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        applyBarAppearance()

        st.current = currentVersionName()

        val style = AppThemeStyle.fromKey(geti(Cfg.K_THEME, 0))
        setContentView(ComposeView(this).apply {
            setContent {
                AppTheme(style) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        UpdateScreen(
                            st = st,
                            onBack = { finish() },
                            onCheck = { check() },
                            onDownload = { download() },
                            onGithub = { openUrl(Update.GITHUB_URL) },
                            onPage = { openUrl(st.pageUrl) }
                        )
                    }
                }
            }
        })

        check()
    }

    override fun onResume() {
        super.onResume()
        applyBarAppearance()
    }

    /** 状态栏 / 导航栏图标跟随日夜间，和设置页保持一致。 */
    private fun applyBarAppearance() {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = !night
        controller.isAppearanceLightNavigationBars = !night
    }

    // ---------- 动作 ----------

    private fun check() {
        if (st.checking) return
        st.checking = true
        st.failed = null

        Thread {
            val result = Update.fetchLatest()
            runOnUiThread {
                st.checking = false
                result.onSuccess { rel ->
                    st.latest = rel.version
                    st.notes = rel.notes.trim()
                    st.pageUrl = rel.pageUrl
                    st.apkUrl = rel.apkUrl
                    st.hasNew = Update.isNewer(rel.version, st.current)
                }.onFailure { t ->
                    st.failed = (t.message ?: t.toString()).take(80)
                }
            }
        }.start()
    }

    /**
     * 用系统下载器拉 APK 到「下载」目录。
     *
     * 不自己起前台服务、也不做 FileProvider：下载器自带通知，完成后点通知就能装。
     * 失败（下载器被禁用等）就退回浏览器，至少用户能手动下。
     */
    private fun download() {
        val url = st.apkUrl ?: return
        val name = Uri.parse(url).lastPathSegment
            ?.takeIf { it.endsWith(".apk", ignoreCase = true) }
            ?: "PadTaskbarMod-latest.apk"
        try {
            val dm = getSystemService(DownloadManager::class.java)
            dm.enqueue(
                DownloadManager.Request(Uri.parse(url))
                    .setTitle(name)
                    .setDescription(getString(R.string.update_download_desc))
                    .setMimeType("application/vnd.android.package-archive")
                    .setNotificationVisibility(
                        DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                    )
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            )
            toast(R.string.toast_downloading)
        } catch (t: Throwable) {
            openUrl(url)
        }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (t: Throwable) {
            toast(R.string.toast_no_browser)
        }
    }

    // ---------- 小工具 ----------

    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()

    private fun currentVersionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (t: Throwable) {
        "?"
    }

    private fun geti(key: String, def: Int): Int = try {
        Settings.System.getInt(contentResolver, key, def)
    } catch (t: Throwable) {
        def
    }
}

// ---------------- 界面 ----------------

@Composable
private fun UpdateScreen(
    st: UpdatePageState,
    onBack: () -> Unit,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onGithub: () -> Unit,
    onPage: () -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        // 顶栏：返回 + 标题（和系统设置子页一个观感）
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    painter = painterResource(R.drawable.ic_back),
                    contentDescription = stringResource(R.string.cd_back),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                stringResource(R.string.update_page_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Banner()
            InfoCard(st)
            NotesCard(st, onPage = onPage)
            Spacer(Modifier.height(4.dp))
        }

        ActionBar(
            canDownload = st.hasNew && st.apkUrl != null,
            onCheck = onCheck,
            onDownload = onDownload,
            onGithub = onGithub
        )
    }
}

/**
 * 顶部横幅：主色 → 第三色的渐变 + 两道柔和的弧形色块，左下角压应用名。
 * 纯 Canvas 画的，不引图片资源，深浅色主题都会自己跟着变。
 */
@Composable
private fun Banner() {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .height(176.dp)
            .clip(MaterialTheme.shapes.extraLarge)
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(
                Brush.linearGradient(
                    colors = listOf(scheme.primaryContainer, scheme.tertiaryContainer),
                    start = androidx.compose.ui.geometry.Offset(0f, 0f),
                    end = androidx.compose.ui.geometry.Offset(w, h)
                )
            )
            // 上弧：从左上向右下压过去的一片浅色
            val top = Path().apply {
                moveTo(0f, h * 0.52f)
                cubicTo(w * 0.30f, h * 0.30f, w * 0.56f, h * 0.86f, w, h * 0.46f)
                lineTo(w, 0f)
                lineTo(0f, 0f)
                close()
            }
            drawPath(top, Color.White.copy(alpha = 0.30f))
            // 下弧：贴着底部的一道，把文字垫起来
            val bottom = Path().apply {
                moveTo(0f, h * 0.78f)
                cubicTo(w * 0.35f, h * 0.62f, w * 0.62f, h * 1.02f, w, h * 0.74f)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(bottom, Color.White.copy(alpha = 0.22f))
        }
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onPrimaryContainer,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 20.dp, bottom = 18.dp)
        )
    }
}

/** 三行信息卡：当前版本 / 最新版本 / 状态。 */
@Composable
private fun InfoCard(st: UpdatePageState) {
    val scheme = MaterialTheme.colorScheme
    val status = when {
        st.checking -> stringResource(R.string.update_status_checking)
        st.failed != null -> stringResource(R.string.update_status_failed)
        st.latest == null -> stringResource(R.string.update_status_unchecked)
        st.hasNew -> stringResource(R.string.update_status_new)
        else -> stringResource(R.string.update_status_latest)
    }
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            InfoRow(stringResource(R.string.update_current), st.current.ifBlank { "—" })
            InfoRow(stringResource(R.string.update_latest_label), st.latest ?: "—")
            InfoRow(
                stringResource(R.string.update_status_label),
                status,
                highlight = st.hasNew,
                showDivider = false
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, highlight: Boolean = false, showDivider: Boolean = true) {
    val scheme = MaterialTheme.colorScheme
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = scheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (highlight) scheme.primary else scheme.onSurface
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 20.dp),
                thickness = 0.8.dp,
                color = scheme.outlineVariant.copy(alpha = 0.7f)
            )
        }
    }
}

/** 更新日志卡：有新版就显示新版的正文，已是最时就显示当前这版的正文。 */
@Composable
private fun NotesCard(st: UpdatePageState, onPage: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val body = when {
        st.failed != null -> stringResource(R.string.update_failed, st.failed!!)
        st.notes.isNotBlank() -> st.notes
        st.latest == null -> stringResource(R.string.update_notes_hint)
        else -> stringResource(R.string.update_notes_empty)
    }
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = scheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(
                stringResource(R.string.update_notes_title),
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurface
            )
            st.latest?.let {
                Spacer(Modifier.height(10.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )
            if (st.latest != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(R.string.update_open_page),
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.primary,
                    modifier = Modifier.clickable(onClick = onPage)
                )
            }
        }
    }
}

/**
 * 底部三个圆形操作，等分排开。
 *
 * 「下载更新」在没有新版或这一版没挂 APK 时置灰——按钮还在原位，只是点不动，
 * 比直接隐藏更容易让人明白「这个动作现在不存在」。
 */
@Composable
private fun ActionBar(
    canDownload: Boolean,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onGithub: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircleAction(
            icon = R.drawable.ic_update,
            label = stringResource(R.string.update_btn_check),
            primary = true
        ) { onCheck() }
        CircleAction(
            icon = R.drawable.ic_download,
            label = stringResource(R.string.update_btn_download),
            enabled = canDownload
        ) { onDownload() }
        CircleAction(
            icon = R.drawable.ic_github,
            label = stringResource(R.string.update_btn_github)
        ) { onGithub() }
    }
}

@Composable
private fun CircleAction(
    icon: Int,
    label: String,
    primary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val alpha = if (enabled) 1f else 0.38f
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(
                    when {
                        primary -> scheme.primary
                        else -> scheme.surfaceContainerHigh
                    }
                )
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = when {
                    !enabled -> scheme.onSurfaceVariant.copy(alpha = alpha)
                    primary -> scheme.onPrimary
                    else -> scheme.onSurfaceVariant
                },
                modifier = Modifier.size(26.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) scheme.onSurfaceVariant else scheme.onSurfaceVariant.copy(alpha = alpha)
        )
    }
}
