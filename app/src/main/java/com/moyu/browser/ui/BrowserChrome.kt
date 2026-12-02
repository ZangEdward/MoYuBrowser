package com.moyu.browser.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 底部地址栏 + 导航栏整体的高度（用于给内容留出空间） */
@Composable
fun bottomBarsHeight(): Dp {
    val navInset = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()
    return navInset + 112.dp
}

/** Material3 地址栏：圆角 Surface + 锁图标 + 刷新 + 嗅探角标 */
@Composable
fun AddressBar(
    url: String,
    loading: Boolean,
    resourceCount: Int,
    onClick: () -> Unit,
    onRefresh: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val display = url.removePrefix("https://").removePrefix("http://").ifBlank { "搜索或输入网址" }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            onClick = onClick,
            modifier = Modifier
                .weight(1f)
                .height(48.dp),
            shape = RoundedCornerShape(24.dp),
            color = colors.surfaceVariant,
            contentColor = colors.onSurface,
            border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.4f))
        ) {
            Row(
                Modifier.padding(start = 14.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (url.startsWith("https")) Icons.Filled.Lock else Icons.Filled.Search,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    tint = colors.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = display,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (url.isBlank()) colors.onSurfaceVariant else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (loading) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = colors.primary
                    )
                } else {
                    IconButton(onClick = onRefresh, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = "刷新",
                            modifier = Modifier.size(18.dp),
                            tint = colors.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(Modifier.width(4.dp))

        BadgedBox(
            badge = {
                if (resourceCount > 0) {
                    Badge { Text("$resourceCount", fontSize = 10.sp) }
                }
            }
        ) {
            IconButton(onClick = onDownload) {
                Icon(
                    Icons.Filled.Download,
                    contentDescription = "嗅探到的资源",
                    tint = if (resourceCount > 0) colors.primary else colors.onSurfaceVariant
                )
            }
        }
    }
}

/** Material3 底部导航栏：后退 / 前进 / 新标签 / 标签数 / 菜单 */
@Composable
fun BottomBar(
    canBack: Boolean,
    canForward: Boolean,
    tabCount: Int,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onNewTab: () -> Unit,
    onShowTabs: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val disabled = colors.onSurfaceVariant.copy(alpha = 0.38f)

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surface,
        tonalElevation = 3.dp,
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, enabled = canBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "后退",
                    tint = if (canBack) colors.onSurface else disabled
                )
            }
            IconButton(onClick = onForward, enabled = canForward) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = "前进",
                    tint = if (canForward) colors.onSurface else disabled
                )
            }
            FilledTonalIconButton(onClick = onNewTab) {
                Icon(Icons.Filled.Add, contentDescription = "新建标签页")
            }
            BadgedBox(
                badge = {
                    if (tabCount > 1) Badge { Text("$tabCount") }
                }
            ) {
                IconButton(onClick = onShowTabs) {
                    Icon(
                        Icons.Filled.Tab,
                        contentDescription = "标签页",
                        tint = colors.onSurface
                    )
                }
            }
            IconButton(onClick = onMenu) {
                Icon(Icons.Filled.MoreVert, contentDescription = "更多", tint = colors.onSurface)
            }
        }
    }
}

/** Material3 起始页：Chrome 风格居中 Logo + 居中的地址/搜索栏 */
@Composable
fun StartPage(
    resourceCount: Int,
    onSearch: () -> Unit,
    onOpenHome: () -> Unit,
    onOpenResources: () -> Unit,
    onOpenSite: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.weight(0.85f))

        // 居中 Logo
        Box(
            Modifier
                .size(72.dp)
                .background(colors.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "墨",
                color = colors.onPrimaryContainer,
                fontWeight = FontWeight.Bold,
                fontSize = 34.sp
            )
        }
        Spacer(Modifier.height(14.dp))
        Text("墨鱼浏览器", style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
        Spacer(Modifier.height(4.dp))
        Text(
            "电脑访问模式 · 资源嗅探",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant
        )

        Spacer(Modifier.height(26.dp))

        // 居中地址/搜索栏
        Surface(
            onClick = onSearch,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(28.dp),
            color = colors.surface,
            tonalElevation = 3.dp,
            shadowElevation = 3.dp,
            border = BorderStroke(1.dp, colors.outlineVariant)
        ) {
            Row(
                Modifier.padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    "搜索或输入网址",
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    Icons.Filled.MoreVert,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = colors.onSurfaceVariant.copy(alpha = 0.6f)
                )
            }
        }

        Spacer(Modifier.height(26.dp))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            QuickAction(Icons.Filled.Star, "必应") { onOpenSite("https://www.bing.com") }
            QuickAction(Icons.Filled.Home, "主页") { onOpenHome() }
            QuickAction(Icons.Filled.Search, "B 站") { onOpenSite("https://www.bilibili.com") }
            QuickAction(Icons.Filled.Download, "嗅探") { onOpenResources() }
        }

        if (resourceCount > 0) {
            Spacer(Modifier.height(18.dp))
            AssistChip(
                onClick = onOpenResources,
                label = { Text("已嗅探 $resourceCount 个资源") },
                leadingIcon = {
                    Icon(
                        Icons.Filled.Download,
                        contentDescription = null,
                        modifier = Modifier.size(AssistChipDefaults.IconSize)
                    )
                }
            )
        }

        Spacer(Modifier.weight(1.15f))
        Spacer(Modifier.height(16.dp + bottomBarsHeight()))
    }
}

@Composable
private fun QuickAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconButton(
            onClick = onClick,
            modifier = Modifier.size(56.dp)
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    }
}

/**
 * 地址输入界面：打开即全选，双击再次全选；剪切板里有网址时给出"粘贴并访问"。
 */
@Composable
fun AddressInput(
    initialText: String,
    onDismiss: () -> Unit,
    onGo: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val startText = if (initialText == "about:blank") "" else initialText

    var field by remember {
        mutableStateOf(
            TextFieldValue(text = startText, selection = TextRange(0, startText.length))
        )
    }
    val focusRequester = remember { FocusRequester() }

    // 剪切板里的网址（只在明确是网址时提示，避免骚扰）
    val clipUrl = remember {
        runCatching {
            clipboard.getText()?.text?.trim()?.takeIf { looksLikeUrl(it) }
        }.getOrNull()
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        // 打开地址栏时全选，直接输入即覆盖旧地址
        field = field.copy(selection = TextRange(0, field.text.length))
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onDismiss) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            TextField(
                value = field,
                onValueChange = { field = it },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    // 双击全选（在 Initial 阶段观察，不消费事件，不影响正常点击定位光标）
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            var lastTime = 0L
                            var lastX = 0f
                            var lastY = 0f
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.type == PointerEventType.Press) {
                                    val change = event.changes.firstOrNull() ?: continue
                                    val now = System.currentTimeMillis()
                                    val close = kotlin.math.abs(change.position.x - lastX) < 80f &&
                                        kotlin.math.abs(change.position.y - lastY) < 80f
                                    if (now - lastTime in 1..350 && close) {
                                        field = field.copy(
                                            selection = TextRange(0, field.text.length)
                                        )
                                    }
                                    lastTime = now
                                    lastX = change.position.x
                                    lastY = change.position.y
                                }
                            }
                        }
                    },
                placeholder = { Text("搜索或输入网址") },
                singleLine = true,
                shape = RoundedCornerShape(26.dp),
                trailingIcon = {
                    if (field.text.isNotEmpty()) {
                        IconButton(onClick = { field = TextFieldValue("") }) {
                            Icon(Icons.Filled.Clear, contentDescription = "清空")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onGo(field.text) }),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent
                )
            )
            TextButton(onClick = { onGo(field.text) }) { Text("前往") }
        }

        if (clipUrl != null && clipUrl != field.text) {
            AssistChip(
                onClick = {
                    field = TextFieldValue(clipUrl, TextRange(0, clipUrl.length))
                    onGo(clipUrl)
                },
                label = {
                    Text(
                        "粘贴并访问：" + clipUrl.take(48),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        Icons.Filled.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(AssistChipDefaults.IconSize)
                    )
                },
                modifier = Modifier.padding(start = 20.dp)
            )
        }

        Spacer(Modifier.height(12.dp))
        Text(
            "输入网址直接访问，输入文字用必应搜索",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Start,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
    }
}

private fun looksLikeUrl(text: String): Boolean {
    if (text.length < 6 || text.contains(' ')) return false
    val lower = text.lowercase()
    if (lower.startsWith("http://") || lower.startsWith("https://")) return true
    // 形如 example.com/path 的裸域名
    val host = text.substringBefore('/').substringBefore(':')
    return host.contains('.') && !host.startsWith('.') && !host.endsWith('.') &&
        host.substringAfterLast('.').length in 2..6
}

/** 顶部细进度条 */
@Composable
fun ProgressLine(progress: Int, visible: Boolean, modifier: Modifier = Modifier) {
    if (!visible) {
        Spacer(Modifier.height(0.dp))
        return
    }
    LinearProgressIndicator(
        progress = { (progress / 100f).coerceIn(0.02f, 1f) },
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = Color.Transparent
    )
}
