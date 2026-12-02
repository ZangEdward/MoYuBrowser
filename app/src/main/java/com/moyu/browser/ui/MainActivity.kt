package com.moyu.browser.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import com.moyu.browser.browser.TabManager
import com.moyu.browser.browser.TabsHost
import com.moyu.browser.download.DownloadEngine
import com.moyu.browser.download.DownloadSettings
import com.moyu.browser.download.DownloadStorage
import com.moyu.browser.model.DownloadTask
import com.moyu.browser.state.BrowserState
import com.moyu.browser.ui.theme.MoYuBrowserTheme
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DownloadEngine.init(this)
        TabManager.init(this)
        openFromIntent(intent)
        setContent {
            MoYuBrowserTheme {
                BrowserScreen()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openFromIntent(intent)
    }

    /** 其他应用（微信/QQ 等）「用浏览器打开」时，直接在当前标签页加载 */
    private fun openFromIntent(intent: Intent?) {
        if (intent == null) return
        val fromData = intent.dataString
        // 有些应用不放在 data 里，而是塞在 EXTRA_TEXT（分享文本常是「标题 + 链接」）
        val fromExtra = intent.getStringExtra(Intent.EXTRA_TEXT)
        val raw = (fromData ?: fromExtra)?.trim() ?: return
        val target = Regex("https?://\\S+").find(raw)?.value ?: raw.substringBefore(' ').trim()
        if (target.startsWith("http://", true) || target.startsWith("https://", true)) {
            TabManager.open(target)
            BrowserState.notifyExternalOpen()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserScreen() {
    val context = LocalContext.current

    // 状态栏区域现在是纯色背景，图标明暗跟随主题，避免看不清
    val view = LocalView.current
    val lightIcons = MaterialTheme.colorScheme.background.luminance() > 0.5f
    SideEffect {
        val window = (context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = lightIcons
            isAppearanceLightNavigationBars = lightIcons
        }
    }

    val url by BrowserState.url.collectAsState()
    val loading by BrowserState.loading.collectAsState()
    val progress by BrowserState.progress.collectAsState()
    val canBack by BrowserState.canGoBack.collectAsState()
    val canForward by BrowserState.canGoForward.collectAsState()
    val desktopMode by BrowserState.desktopMode.collectAsState()
    val showHome by BrowserState.showHome.collectAsState()
    val resources by BrowserState.resources.collectAsState()
    val tasks by BrowserState.tasks.collectAsState()
    val message by BrowserState.message.collectAsState()

    // SnapshotStateList，读写都会触发重组
    val tabs = TabManager.tabs
    val activeId = TabManager.activeId

    var showAddressInput by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    var showResources by remember { mutableStateOf(false) }
    var showTasks by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showThreadDialog by remember { mutableStateOf(false) }
    var showTabs by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<DownloadTask?>(null) }

    val externalOpen by BrowserState.externalOpen.collectAsState()
    // 从微信等应用跳进来时，收起所有浮层，直接看网页
    LaunchedEffect(externalOpen) {
        if (externalOpen > 0) {
            showAddressInput = false
            menuExpanded = false
            showResources = false
            showTasks = false
            showTabs = false
            showAbout = false
            showThreadDialog = false
        }
    }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        if (message.isNotBlank()) {
            snackbar.showSnackbar(message)
            BrowserState.postMessage("")
        }
    }

    val resourceSheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val taskSheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val tabsSheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // 返回键分层：关浮层 → 关菜单 → 回到网页 → 网页历史后退 → 关闭空标签 → 退到后台
    fun handleBack() {
        when {
            showAddressInput -> showAddressInput = false
            menuExpanded -> menuExpanded = false
            showHome && url.isNotBlank() -> TabManager.setActiveHome(false)
            canBack -> TabManager.goBack()
            showHome && tabs.size > 1 -> TabManager.close(activeId)
            else -> (context as? Activity)?.moveTaskToBack(true)
        }
    }
    BackHandler(
        enabled = !showResources && !showTasks && !showTabs && !showThreadDialog && !showAbout
    ) { handleBack() }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // 所有标签的 WebView 容器（只显示当前标签）。
        // 系统状态栏区域不铺页面内容，避免网页/工具栏盖住状态栏图标。
        TabsHost(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(bottom = bottomBarsHeight())
        )

        // 起始页覆盖层
        androidx.compose.animation.AnimatedVisibility(
            visible = showHome,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120))
        ) {
            StartPage(
                resourceCount = resources.size,
                onSearch = { showAddressInput = true },
                onOpenHome = { TabManager.setActiveHome(true) },
                onOpenResources = {
                    if (resources.isNotEmpty()) showResources = true
                    else BrowserState.postMessage("先打开页面并播放视频，再回来看看")
                },
                onOpenSite = { site -> navigate(site) }
            )
        }

        // 顶部进度条
        Box(Modifier.statusBarsPadding()) {
            ProgressLine(progress = progress, visible = loading && !showHome)
        }

        // 底部地址栏 + 导航栏（整条不透明，避免网页内容从缝隙透出）
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
        ) {
            if (!showHome && !showAddressInput) {
                AddressBar(
                    url = url,
                    loading = loading,
                    resourceCount = resources.size,
                    onClick = { showAddressInput = true },
                    onRefresh = { TabManager.reload() },
                    onDownload = {
                        if (resources.isNotEmpty()) showResources = true
                        else BrowserState.postMessage("先播放视频或音频，再点这里")
                    }
                )
            }
            BottomBar(
                canBack = canBack || (showHome && url.isNotBlank()),
                canForward = canForward,
                tabCount = tabs.size,
                onBack = { handleBack() },
                onForward = { TabManager.goForward() },
                onNewTab = { TabManager.newTab() },
                onShowTabs = { showTabs = true },
                onMenu = { menuExpanded = true }
            )

            Box(Modifier.align(Alignment.End)) {
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("电脑访问模式：${if (desktopMode) "开" else "关"}") },
                        leadingIcon = {
                            if (desktopMode) Icon(Icons.Filled.Check, contentDescription = null)
                        },
                        onClick = {
                            BrowserState.setDesktopMode(!desktopMode)
                            menuExpanded = false
                            BrowserState.postMessage(if (desktopMode) "已切换为移动模式" else "已切换为电脑模式")
                            TabManager.reload()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("标签页（${tabs.size}）") },
                        onClick = { menuExpanded = false; showTabs = true }
                    )
                    DropdownMenuItem(
                        text = { Text("下载管理（${tasks.size}）") },
                        onClick = { menuExpanded = false; showTasks = true }
                    )
                    DropdownMenuItem(
                        text = { Text("下载线程：${DownloadSettings.connections} 路") },
                        onClick = { menuExpanded = false; showThreadDialog = true }
                    )
                    DropdownMenuItem(
                        text = { Text("清空嗅探记录") },
                        onClick = { menuExpanded = false; BrowserState.clearResources() }
                    )
                    DropdownMenuItem(
                        text = { Text("关于") },
                        leadingIcon = { Icon(Icons.Filled.Info, contentDescription = null) },
                        onClick = { menuExpanded = false; showAbout = true }
                    )
                }
            }
        }

        // 地址输入（覆盖全屏，带剪切板识别与全选）
        if (showAddressInput) {
            AddressInput(
                initialText = if (showHome) "" else url,
                onDismiss = { showAddressInput = false },
                onGo = { text ->
                    showAddressInput = false
                    if (text.isNotBlank()) navigate(text)
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // 提示条浮在地址栏/导航栏上方，不遮挡底部按钮
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomBarsHeight(), start = 12.dp, end = 12.dp)
        ) { data ->
            Snackbar(
                snackbarData = data,
                shape = RoundedCornerShape(14.dp),
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurface
            )
        }
    }

    if (showResources) {
        ModalBottomSheet(onDismissRequest = { showResources = false }, sheetState = resourceSheet) {
            ResourceSheet(
                resources = resources,
                onDownload = { resource ->
                    DownloadEngine.enqueue(resource)
                    BrowserState.removeResource(resource.url)
                    BrowserState.postMessage("已加入下载：${resource.title}")
                },
                onClear = { BrowserState.clearResources() }
            )
        }
    }

    if (showTasks) {
        ModalBottomSheet(onDismissRequest = { showTasks = false }, sheetState = taskSheet) {
            TaskSheet(
                tasks = tasks,
                onOpen = { task -> openFile(context, task) },
                onShare = { task -> shareFile(context, task) },
                onDelete = { task -> pendingDelete = task }
            )
        }
    }

    if (showTabs) {
        ModalBottomSheet(onDismissRequest = { showTabs = false }, sheetState = tabsSheet) {
            TabsSheet(
                tabs = tabs,
                activeId = activeId,
                onSelect = { id -> TabManager.select(id); showTabs = false },
                onClose = { id -> TabManager.close(id) },
                onNewTab = { TabManager.newTab(); showTabs = false }
            )
        }
    }

    pendingDelete?.let { task ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除下载文件") },
            text = { Text("将从设备上删除「${task.title}」及下载记录，无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    val ok = DownloadStorage.delete(context, task)
                    BrowserState.removeTask(task.id)
                    pendingDelete = null
                    BrowserState.postMessage(if (ok) "已删除文件" else "已移除记录，文件可能已被手动删除")
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }

    if (showThreadDialog) {
        AlertDialog(
            onDismissRequest = { showThreadDialog = false },
            title = { Text("下载线程数") },
            text = {
                Column {
                    Text(
                        "线程越多通常越快，但过多可能被源站限制。直链与 m3u8 分片均使用此设置。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    DownloadSettings.options.forEach { count ->
                        TextButton(
                            onClick = {
                                DownloadSettings.connections = count
                                showThreadDialog = false
                                BrowserState.postMessage("下载线程已设为 $count 路")
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (count == DownloadSettings.connections) "✓ $count 路（当前）" else "$count 路",
                                modifier = Modifier.fillMaxWidth(),
                                color = if (count == DownloadSettings.connections) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showThreadDialog = false }) { Text("关闭") } }
        )
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text("关于") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("墨鱼浏览器 · v1.7", style = MaterialTheme.typography.titleMedium)
                    Text("Material 3 界面，默认电脑访问模式，基于系统 Chromium 内核，支持多标签页。")
                    Text("播放视频或音频时自动嗅探资源并显示文件大小，m3u8 合并转封装 MP4，B 站自动解析 DASH 音视频合并。")
                    Text("下载复用浏览器 Cookie 与请求头，支持多线程 Range 分片提速。")
                    Spacer(Modifier.height(4.dp))
                    Text("这是送给小苏的专用浏览器。")
                }
            },
            confirmButton = { TextButton(onClick = { showAbout = false }) { Text("知道了") } }
        )
    }
}

/** 在标签页里打开一个地址 */
private fun navigate(text: String) {
    TabManager.open(text)
}

private fun openFile(context: android.content.Context, task: DownloadTask) {
    try {
        val uri = task.outputUri?.let { Uri.parse(it) }
            ?: task.outputPath?.let { path ->
                val file = File(path)
                if (!file.exists()) return
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
            ?: return
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, DownloadStorage.mimeOf(task.outputPath ?: task.title))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        BrowserState.postMessage("打开失败，请到下载目录手动查看")
    }
}

private fun shareFile(context: android.content.Context, task: DownloadTask) {
    try {
        val intent = DownloadStorage.shareIntent(context, task)
        if (intent == null) {
            BrowserState.postMessage("找不到文件，可能已被删除")
            return
        }
        context.startActivity(Intent.createChooser(intent, "分享到").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    } catch (_: Exception) {
        BrowserState.postMessage("分享失败，请到下载目录手动操作")
    }
}
