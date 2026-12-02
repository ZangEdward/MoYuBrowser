package com.moyu.browser.browser

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.moyu.browser.state.BrowserState
import java.util.UUID

/**
 * 一个标签页：独立 WebView、独立前进后退历史、独立起始页状态。
 */
class Tab(val id: String = UUID.randomUUID().toString()) {
    var title by mutableStateOf("新标签页")
    var url by mutableStateOf("")
    var showHome by mutableStateOf(true)
    var loading by mutableStateOf(false)
    var progress by mutableStateOf(0)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)

    /** 供 Chromium IO 线程读取的当前地址（Compose State 不能跨线程读） */
    @Volatile
    var rawUrl: String = ""

    /** WebView 创建后才有；关闭标签时销毁 */
    var controller: BrowserController? = null

    /** WebView 还没创建时先记下要打开的地址 */
    var pendingUrl: String? = null

    val webView: WebView? get() = controller?.webView
}

/**
 * 多标签管理器。
 *
 * 每个标签持有自己的 WebView，全部挂在一个 FrameLayout 里，只显示当前标签，
 * 这样切换标签不会丢历史、不会重新加载。UI 通过 SnapshotState 观察变化。
 */
object TabManager {

    val tabs = mutableStateListOf<Tab>()

    var activeId by mutableStateOf("")
        private set

    private var container: FrameLayout? = null

    @SuppressLint("StaticFieldLeak")
    private var appContext: Context? = null

    val active: Tab?
        get() = tabs.firstOrNull { it.id == activeId } ?: tabs.firstOrNull()

    fun isActive(tab: Tab): Boolean = tab.id == activeId

    fun init(context: Context) {
        if (appContext == null) appContext = context.applicationContext
        if (tabs.isEmpty()) {
            val tab = Tab()
            tabs.add(tab)
            activeId = tab.id
            mirror(tab)
        }
    }

    /** Compose 里的容器就绪：把已有标签的 WebView 建出来 / 重新挂到新容器 */
    fun attachContainer(view: FrameLayout) {
        container = view
        tabs.forEach { tab ->
            val existing = tab.webView
            when {
                existing == null -> ensureView(tab)
                existing.parent !== view -> {
                    // Activity 重建（旋转、切换深色模式）后容器换了，把 WebView 迁过来
                    (existing.parent as? FrameLayout)?.removeView(existing)
                    view.addView(
                        existing,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    )
                }
            }
        }
        showOnlyActive()
    }

    fun detachContainer(view: FrameLayout) {
        if (container === view) container = null
    }

    fun newTab(url: String? = null): Tab {
        val tab = Tab()
        tabs.add(tab)
        ensureView(tab)
        select(tab.id)
        if (!url.isNullOrBlank()) openInTab(tab, url)
        return tab
    }

    fun select(id: String) {
        val tab = tabs.firstOrNull { it.id == id } ?: return
        activeId = id
        showOnlyActive()
        mirror(tab)
        // 切回页面时按当前 URL 重新注入嗅探器
        tab.controller?.injectSniffer()
    }

    fun close(id: String) {
        val index = tabs.indexOfFirst { it.id == id }
        if (index < 0) return
        val tab = tabs[index]
        container?.let { host ->
            tab.webView?.let { host.removeView(it) }
        }
        runCatching { tab.webView?.destroy() }
        tab.controller = null
        tabs.removeAt(index)

        if (tabs.isEmpty()) {
            val fresh = Tab()
            tabs.add(fresh)
            ensureView(fresh)
            activeId = fresh.id
            showOnlyActive()
            mirror(fresh)
            return
        }
        if (activeId == id) {
            val next = tabs[index.coerceAtMost(tabs.lastIndex)]
            select(next.id)
        }
    }

    fun closeOthers(keepId: String) {
        tabs.filter { it.id != keepId }.map { it.id }.forEach { close(it) }
        select(keepId)
    }

    fun setActiveHome(home: Boolean) {
        val tab = active ?: return
        tab.showHome = home
        if (isActive(tab)) BrowserState.setShowHome(home)
    }

    fun openInTab(tab: Tab, url: String) {
        val target = BrowserController.normalizeUrl(url)
        tab.url = target
        tab.showHome = false
        val controller = tab.controller
        if (controller == null) {
            tab.pendingUrl = target
        } else {
            tab.pendingUrl = null
            controller.load(target)
        }
        if (isActive(tab)) {
            BrowserState.setUrl(target)
            BrowserState.setShowHome(false)
        }
    }

    /** 当前标签执行操作：新建 / 打开 */
    fun open(url: String) {
        val tab = active
        if (tab == null) newTab(url) else openInTab(tab, url)
    }

    fun reload() = active?.controller?.reload()
    fun goBack() = active?.controller?.goBack()
    fun goForward() = active?.controller?.goForward()
    fun injectSniffer() = active?.controller?.injectSniffer()

    // ---- 供 WebViewClient 回调更新标签状态 ----

    fun onUrlChanged(tab: Tab, url: String?) {
        if (url.isNullOrBlank()) return
        tab.url = url
        tab.rawUrl = url
        if (isActive(tab)) BrowserState.setUrl(url)
    }

    fun onTitleChanged(tab: Tab, title: String?) {
        if (title.isNullOrBlank()) return
        tab.title = title
        if (isActive(tab)) BrowserState.setTitle(title)
    }

    fun onHistoryChanged(tab: Tab, canBack: Boolean, canForward: Boolean) {
        tab.canGoBack = canBack
        tab.canGoForward = canForward
        if (isActive(tab)) BrowserState.setNavigation(canBack, canForward)
    }

    fun onLoadingChanged(tab: Tab, loading: Boolean, progress: Int) {
        tab.loading = loading
        tab.progress = progress
        if (isActive(tab)) {
            BrowserState.setLoading(loading)
            BrowserState.setProgress(progress)
        }
    }

    /** 页面开始加载：离开起始页 */
    fun onPageStarted(tab: Tab) {
        tab.showHome = false
        if (isActive(tab)) BrowserState.setShowHome(false)
    }

    // ---- 内部 ----

    private fun ensureView(tab: Tab) {
        if (tab.controller != null) return
        val context = appContext ?: return
        val host = container ?: return
        val controller = BrowserController()
        val view = createWebView(context, controller, tab)
        controller.attach(view)
        host.addView(
            view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        view.visibility = if (tab.id == activeId) android.view.View.VISIBLE else android.view.View.GONE
        tab.controller = controller

        val pending = tab.pendingUrl
        if (pending != null) {
            tab.pendingUrl = null
            controller.load(pending)
        } else if (tab.url.isNotBlank() && !tab.showHome) {
            controller.load(tab.url)
        }
    }

    private fun showOnlyActive() {
        val host = container ?: return
        tabs.forEach { tab ->
            val view = tab.webView ?: return@forEach
            view.visibility = if (tab.id == activeId) android.view.View.VISIBLE else android.view.View.GONE
        }
        host.bringToFront()
    }

    private fun mirror(tab: Tab) {
        BrowserState.setUrl(tab.url)
        BrowserState.setTitle(tab.title)
        BrowserState.setShowHome(tab.showHome)
        BrowserState.setNavigation(tab.canGoBack, tab.canGoForward)
        BrowserState.setLoading(tab.loading)
        BrowserState.setProgress(tab.progress)
    }
}
