package com.moyu.browser.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.moyu.browser.browser.BrowserController
import com.moyu.browser.browser.BrowserView
import com.moyu.browser.download.DownloadEngine
import com.moyu.browser.download.DownloadSettings
import com.moyu.browser.model.DownloadTask
import com.moyu.browser.model.MediaResource
import com.moyu.browser.state.BrowserState
import com.moyu.browser.ui.theme.MoYuBrowserTheme
import com.moyu.browser.ui.theme.errorColor
import com.moyu.browser.ui.theme.successColor
import com.moyu.browser.util.FileUtils
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DownloadEngine.init(this)
        setContent {
            MoYuBrowserTheme {
                BrowserScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserScreen() {
    val context = LocalContext.current
    val controller = remember { BrowserController() }

    val url by BrowserState.url.collectAsState()
    val title by BrowserState.title.collectAsState()
    val loading by BrowserState.loading.collectAsState()
    val progress by BrowserState.progress.collectAsState()
    val canBack by BrowserState.canGoBack.collectAsState()
    val canForward by BrowserState.canGoForward.collectAsState()
    val desktopMode by BrowserState.desktopMode.collectAsState()
    val showHome by BrowserState.showHome.collectAsState()
    val userNavigated by BrowserState.userNavigated.collectAsState()
    val resources by BrowserState.resources.collectAsState()
    val tasks by BrowserState.tasks.collectAsState()
    val message by BrowserState.message.collectAsState()

    var showAddressInput by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    var showResources by remember { mutableStateOf(false) }
    var showTasks by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showThreadDialog by remember { mutableStateOf(false) }
    var showTabs by remember { mutableStateOf(false) }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        if (message.isNotBlank()) {
            snackbar.showSnackbar(message)
            BrowserState.postMessage("")
        }
    }
    LaunchedEffect(Unit) {
        controller.load(url, userInitiated = false)
    }

    val resourceSheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val taskSheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // 返回键分层处理：关浮层 → 关菜单 → 回到网页 → 网页历史后退 → 退到后台
    // 弹窗/底部弹层打开时禁用本处理器，交给它们自己的返回逻辑关闭。
    fun handleBack() {
        when {
            showAddressInput -> showAddressInput = false
            menuExpanded -> menuExpanded = false
            showHome && userNavigated -> BrowserState.setShowHome(false)
            canBack -> controller.goBack()
            else -> (context as? Activity)?.moveTaskToBack(true)
        }
    }
    BackHandler(
        enabled = !showResources && !showTasks && !showTabs && !showThreadDialog && !showAbout
    ) { handleBack() }

    Box(Modifier.fillMaxSize()) {
        // WebView 常驻底层，避免切换新标签页时销毁重建、丢失历史
        BrowserView(controller, Modifier.fillMaxSize())

        // 新标签页覆盖层（带 Edge 风格淡入淡出 + 滑动动画）
        androidx.compose.animation.AnimatedVisibility(
            visible = showHome,
            enter = fadeIn(tween(260)) + slideInVertically { -it / 20 },
            exit = fadeOut(tween(180)) + slideOutVertically { -it / 20 }
        ) {
            NewTabPage(
                onSearch = { text ->
                    if (text.isBlank()) showAddressInput = true
                    else navigate(controller, text)
                },
                onOpenHome = { BrowserState.setShowHome(true) }
            )
        }

        // 顶部细进度条
        EdgeProgressBar(progress = progress, visible = loading && !showHome)

        // 底部地址栏 + 导航栏
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            if (!showHome && !showAddressInput) {
                EdgeAddressBar(
                    url = url,
                    title = title,
                    loading = loading,
                    resourceCount = resources.size,
                    onClick = { showAddressInput = true },
                    onRefresh = { controller.reload() },
                    onDownload = {
                        if (resources.isNotEmpty()) showResources = true
                        else BrowserState.postMessage("暂未嗅探到媒体资源，播放视频或音频后再试")
                    }
                )
            }
            EdgeBottomNav(
                canBack = canBack || (showHome && userNavigated),
                canForward = canForward,
                tabCount = 1,
                onBack = { handleBack() },
                onForward = { controller.goForward() },
                onNewTab = { BrowserState.setShowHome(true) },
                onShowTabs = { showTabs = true },
                onMenu = { menuExpanded = true }
            )

            // 菜单（锚定在底部菜单按钮附近）
            Box(Modifier.align(Alignment.End)) {
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("电脑访问模式：${if (desktopMode) "开" else "关"}") },
                        leadingIcon = { if (desktopMode) androidx.compose.material3.Icon(Icons.Filled.Check, contentDescription = null) },
                        onClick = {
                            BrowserState.setDesktopMode(!desktopMode)
                            menuExpanded = false
                            BrowserState.postMessage(if (desktopMode) "已切换为移动模式" else "已切换为电脑模式")
                            controller.reload()
                        }
                    )
                    DropdownMenuItem(text = { Text("下载管理（${tasks.size}）") },
                        onClick = { menuExpanded = false; showTasks = true })
                    DropdownMenuItem(text = { Text("下载线程：${DownloadSettings.connections} 路") },
                        onClick = { menuExpanded = false; showThreadDialog = true })
                    DropdownMenuItem(text = { Text("清空嗅探记录") },
                        onClick = { menuExpanded = false; BrowserState.clearResources() })
                    DropdownMenuItem(
                        text = { Text("关于") },
                        leadingIcon = { androidx.compose.material3.Icon(Icons.Filled.Info, contentDescription = null) },
                        onClick = { menuExpanded = false; showAbout = true }
                    )
                }
            }
        }

        // 地址输入界面（覆盖全屏）
        if (showAddressInput) {
            AddressInput(
                initialText = if (showHome) "" else url,
                onDismiss = { showAddressInput = false },
                onGo = { text ->
                    showAddressInput = false
                    if (text.isNotBlank()) navigate(controller, text)
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        SnackbarHost(hostState = snackbar, modifier = Modifier.align(Alignment.BottomCenter))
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
            TaskSheet(tasks = tasks, onOpen = { task -> openFile(context, task) })
        }
    }

    if (showTabs) {
        ModalBottomSheet(onDismissRequest = { showTabs = false }) {
            TabsSheet(
                currentTitle = title.ifBlank { url },
                onNewTab = { showTabs = false; BrowserState.setShowHome(true) },
                onCurrent = { showTabs = false; BrowserState.setShowHome(false) }
            )
        }
    }

    if (showThreadDialog) {
        AlertDialog(
            onDismissRequest = { showThreadDialog = false },
            title = { Text("下载线程数") },
            text = {
                Column {
                    Text("线程越多通常越快，但过多可能被源站限制。直链与 m3u8 分片均使用此设置。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                Column {
                    Text("墨鱼浏览器 · v1.4", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text("Edge 风格界面，默认电脑访问模式，基于系统 Chromium 内核。")
                    Text("播放视频或音频时自动嗅探资源，显示文件大小，可从地址栏下载；m3u8 会合并转封装为 MP4。")
                    Text("下载复用浏览器 Cookie 与请求头，支持多线程 Range 分片提速。")
                    Spacer(Modifier.height(6.dp))
                    Text("这是送给小苏的专用浏览器。")
                }
            },
            confirmButton = { TextButton(onClick = { showAbout = false }) { Text("知道了") } }
        )
    }
}

private fun navigate(controller: BrowserController, text: String) {
    val target = BrowserController.normalizeUrl(text)
    BrowserState.setShowHome(false)
    controller.load(target)
}

@Composable
private fun TabsSheet(currentTitle: String, onNewTab: () -> Unit, onCurrent: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("标签页", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            onClick = onCurrent
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Icon(Icons.Filled.Download, contentDescription = null)
                Spacer(Modifier.width(12.dp))
                Text(currentTitle, maxLines = 1, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onNewTab, modifier = Modifier.fillMaxWidth()) { Text("＋ 新建标签页") }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ResourceSheet(
    resources: List<MediaResource>,
    onDownload: (MediaResource) -> Unit,
    onClear: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("嗅探到的资源", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onClear) { Text("清空") }
        }
        Spacer(Modifier.height(6.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(resources, key = { it.id }) { item ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(item.title.ifBlank { "未命名资源" }, fontWeight = FontWeight.SemiBold, maxLines = 2)
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(item.kindLabel, style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                when {
                                    item.sizeBytes > 0 -> FileUtils.humanSize(item.sizeBytes)
                                    item.sizeBytes == 0L -> "大小未知"
                                    else -> "探测大小中…"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(item.url, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        Spacer(Modifier.height(10.dp))
                        androidx.compose.material3.Button(onClick = { onDownload(item) }, modifier = Modifier.fillMaxWidth()) {
                            androidx.compose.material3.Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("下载资源")
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun TaskSheet(tasks: List<DownloadTask>, onOpen: (DownloadTask) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("下载任务", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        if (tasks.isEmpty()) {
            Text("暂无下载任务", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(tasks, key = { it.id }) { task ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(task.title, fontWeight = FontWeight.SemiBold, maxLines = 2)
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val color = when (task.status) {
                                    DownloadTask.Status.DONE -> successColor()
                                    DownloadTask.Status.FAILED -> errorColor()
                                    else -> MaterialTheme.colorScheme.primary
                                }
                                Text(task.status.label, color = color, style = MaterialTheme.typography.labelLarge)
                                Spacer(Modifier.weight(1f))
                                if (task.status in listOf(DownloadTask.Status.DOWNLOADING, DownloadTask.Status.MERGING)) {
                                    Text("${task.progress}%", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (task.status in listOf(DownloadTask.Status.DOWNLOADING, DownloadTask.Status.MERGING)) {
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(progress = { task.progress / 100f }, modifier = Modifier.fillMaxWidth())
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(task.detail, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                            if (task.status == DownloadTask.Status.DONE && task.outputPath != null) {
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(onClick = { onOpen(task) }) { Text("打开文件") }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

private fun openFile(context: android.content.Context, task: DownloadTask) {
    try {
        val uri = task.outputUri?.let { Uri.parse(it) }
            ?: task.outputPath?.let { path ->
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(path))
            }
            ?: return
        val mime = when (task.outputPath?.substringAfterLast('.', "")?.lowercase()) {
            "mp3", "m4a", "aac", "wav" -> "audio/*"
            else -> "video/*"
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        BrowserState.postMessage("打开失败，请到下载目录手动查看")
    }
}
