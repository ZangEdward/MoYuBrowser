package com.moyu.browser.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.with
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Edge 风格底部胶囊地址栏 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun EdgeAddressBar(
    url: String,
    title: String,
    loading: Boolean,
    resourceCount: Int,
    onClick: () -> Unit,
    onRefresh: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface == Color(0xFF29292E)
    val glassTint = if (isDark) Glass.DarkTint else Glass.LightTint
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val primary = MaterialTheme.colorScheme.primary

    val displayText = url.removePrefix("https://").removePrefix("http://").take(48).ifBlank { "搜索或输入网址" }
    val addressShape = RoundedCornerShape(26.dp)
    val pressSource = remember { MutableInteractionSource() }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 地址胶囊（液态玻璃）
        Row(
            modifier = Modifier
                .weight(1f)
                .height(50.dp)
                .then(Glass.panel(tint = glassTint, shape = addressShape, elevation = 12.dp,
                    pressScale = 0.98f, interactionSource = pressSource))
                .clickable(
                    interactionSource = pressSource,
                    indication = null,
                    onClick = onClick
                )
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.Lock,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = if (url.startsWith("https")) primary else onSurfaceVariant
            )
            Spacer(Modifier.width(8.dp))
            AnimatedContent(
                targetState = displayText,
                transitionSpec = { fadeIn(tween(220)) with fadeOut(tween(120)) },
                label = "address"
            ) { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (url.isBlank()) onSurfaceVariant else onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.weight(1f))
            if (loading) {
                androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = primary
                )
            } else {
                IconButton(onClick = onRefresh, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Refresh, contentDescription = "刷新", modifier = Modifier.size(18.dp), tint = onSurface)
                }
            }
        }

        Spacer(Modifier.width(4.dp))

        // 嗅探下载角标
        BadgedBox(
            badge = {
                if (resourceCount > 0) {
                    Badge { Text("$resourceCount", fontSize = 10.sp) }
                }
            }
        ) {
            IconButton(onClick = onDownload) {
                Icon(Icons.Filled.Download, contentDescription = "嗅探到的资源", tint = if (resourceCount > 0) primary else onSurface)
            }
        }
    }
}

/** Edge 风格底部导航栏：后退 / 前进 / 新建标签 / 标签数 / 菜单 */
@Composable
fun EdgeBottomNav(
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
    val isDark = MaterialTheme.colorScheme.surface == Color(0xFF29292E)
    val glassTint = if (isDark) Glass.DarkTint else Glass.LightTint
    val onSurface = MaterialTheme.colorScheme.onSurface
    val disabled = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .navigationBarsPadding()
            .height(56.dp)
            .then(Glass.panel(tint = glassTint, shape = RoundedCornerShape(28.dp), elevation = 12.dp))
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, enabled = canBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "后退",
                tint = if (canBack) onSurface else disabled, modifier = Modifier.size(24.dp))
        }
        IconButton(onClick = onForward, enabled = canForward) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "前进",
                tint = if (canForward) onSurface else disabled, modifier = Modifier.size(24.dp))
        }
        IconButton(onClick = onNewTab) {
            Icon(Icons.Filled.Add, contentDescription = "新建标签页", tint = onSurface, modifier = Modifier.size(26.dp))
        }
        // 标签数方框
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(8.dp))
                .border(1.5.dp, onSurface, RoundedCornerShape(8.dp))
                .clickable(onClick = onShowTabs),
            contentAlignment = Alignment.Center
        ) {
            Text("$tabCount", color = onSurface, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
        IconButton(onClick = onMenu) {
            Icon(Icons.Filled.Menu, contentDescription = "菜单", tint = onSurface, modifier = Modifier.size(24.dp))
        }
    }
}

/** Edge 风格新标签页：渐变壁纸 + 快捷方式 + 搜索框 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NewTabPage(
    onSearch: (String) -> Unit,
    onOpenHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    Box(modifier = modifier.fillMaxSize()) {
        // 渐变背景（模拟 Edge 壁纸）
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF1B2A4A),
                            Color(0xFF3C4E78),
                            Color(0xFF8A6E8C),
                            Color(0xFFD09A76)
                        )
                    )
                )
        )

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(24.dp))

            // 顶部头像 + 天气胶囊
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center
                ) {
                    Text("墨", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
                Spacer(Modifier.width(10.dp))
                Row(
                    Modifier
                        .then(Glass.panel(tint = Glass.DarkTint, shape = RoundedCornerShape(18.dp), elevation = 6.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("☀", color = Color(0xFFFFD580), fontSize = 16.sp)
                    Spacer(Modifier.width(4.dp))
                    Text("18°C", color = Color.White, fontSize = 13.sp)
                }
            }

            Spacer(Modifier.weight(0.45f))

            // 快捷方式
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Shortcut(icon = Icons.Filled.Star, label = "收藏夹", color = Color(0xFF2E7DD1)) { onSearch("https://www.bing.com") }
                Shortcut(icon = Icons.Filled.Home, label = "主页", color = Color(0xFF0F6CBD)) { onOpenHome() }
                Shortcut(icon = Icons.Filled.Search, label = "B站", color = Color(0xFFFB7299)) { onSearch("https://www.bilibili.com") }
                Shortcut(icon = Icons.Filled.Download, label = "下载", color = Color(0xFF34A853)) { onSearch("https://www.bing.com") }
                Shortcut(icon = Icons.Filled.Add, label = "添加", color = Color.White.copy(alpha = 0.25f)) { onSearch("https://www.bing.com") }
            }

            Spacer(Modifier.height(28.dp))

            // Copilot 风格提示卡片（液态玻璃）
            Box(
                Modifier
                    .fillMaxWidth()
                    .then(Glass.panel(tint = Glass.DarkTint, shape = RoundedCornerShape(20.dp), elevation = 14.dp))
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("墨鱼浏览器", color = Color(0xFFCFD6E6), fontSize = 12.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "播放视频时自动嗅探资源，一键多线程下载",
                            color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF0F6CBD), Color(0xFF8A6E8C), Color(0xFF34A853))
                                )
                            )
                    )
                }
            }

            Spacer(Modifier.weight(0.55f))

            // 底部搜索框（液态玻璃）
            val searchPress = remember { MutableInteractionSource() }
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .then(Glass.panel(tint = Glass.LightTint, shape = RoundedCornerShape(26.dp), elevation = 16.dp,
                        pressScale = 0.98f, interactionSource = searchPress))
                    .clickable(interactionSource = searchPress, indication = null) { onSearch("") }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = onSurfaceVariant, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("搜索或输入网址", color = onSurfaceVariant, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Icon(Icons.Filled.Menu, contentDescription = null, tint = onSurfaceVariant, modifier = Modifier.size(18.dp))
            }

            // 给底部地址栏/导航栏留出空间，避免搜索框被压在导航栏下面
            Spacer(Modifier.height(24.dp + bottomBarsHeight()))
        }
    }
}

/** 底部胶囊地址栏 + 导航栏占用的高度（含系统导航条 inset） */
@Composable
fun bottomBarsHeight(): Dp {
    val navInset = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()
    return navInset + 56.dp
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Shortcut(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(color)
                .combinedClickable(onClick = onClick, onLongClick = {}),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, color = Color.White, fontSize = 12.sp)
    }
}

/** 地址输入界面：点击地址栏后展开，类似 Edge 的地址栏聚焦态 */
@Composable
fun AddressInput(
    initialText: String,
    onDismiss: () -> Unit,
    onGo: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var text by remember { mutableStateOf(initialText) }
    val focusRequester = remember { FocusRequester() }
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val surface = MaterialTheme.colorScheme.surface
    val primary = MaterialTheme.colorScheme.primary

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDismiss) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = onSurface)
            }
            TextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .focusRequester(focusRequester)
                    .clip(RoundedCornerShape(26.dp)),
                placeholder = { Text("搜索或输入网址", color = onSurfaceVariant) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onGo(text) }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = surface,
                    unfocusedContainerColor = surface,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                )
            )
            TextButton(onClick = { onGo(text) }) { Text("前往", color = primary) }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            "输入网址直接访问，输入文字使用 Bing 搜索",
            color = onSurfaceVariant,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
    }
}

/** 顶部细进度条（Edge 加载时顶部一条线） */
@Composable
fun EdgeProgressBar(progress: Int, visible: Boolean, modifier: Modifier = Modifier) {
    val animated by animateFloatAsState(
        targetValue = if (visible) (progress / 100f).coerceIn(0.05f, 1f) else 0f,
        animationSpec = tween(180),
        label = "progress"
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(3.dp)
            .alpha(if (visible) 1f else 0f)
    ) {
        Box(
            Modifier
                .fillMaxWidth(animated)
                .height(3.dp)
                .background(MaterialTheme.colorScheme.primary)
        )
    }
}
