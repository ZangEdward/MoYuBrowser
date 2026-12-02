package com.moyu.browser.state

import com.moyu.browser.model.DownloadTask
import com.moyu.browser.model.MediaResource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object BrowserState {

    private val _url = MutableStateFlow("https://www.bing.com")
    val url = _url.asStateFlow()
    fun setUrl(value: String) { _url.value = value }

    private val _title = MutableStateFlow("")
    val title = _title.asStateFlow()
    fun setTitle(value: String) { _title.value = value }

    private val _loading = MutableStateFlow(false)
    val loading = _loading.asStateFlow()
    fun setLoading(value: Boolean) { _loading.value = value }

    private val _progress = MutableStateFlow(0)
    val progress = _progress.asStateFlow()
    fun setProgress(value: Int) { _progress.value = value }

    private val _canGoBack = MutableStateFlow(false)
    val canGoBack = _canGoBack.asStateFlow()
    private val _canGoForward = MutableStateFlow(false)
    val canGoForward = _canGoForward.asStateFlow()
    fun setNavigation(canBack: Boolean, canForward: Boolean) {
        _canGoBack.value = canBack
        _canGoForward.value = canForward
    }

    private val _desktopMode = MutableStateFlow(true)
    val desktopMode = _desktopMode.asStateFlow()
    fun setDesktopMode(value: Boolean) { _desktopMode.value = value }

    /** 当前是否显示新标签页（Edge 风格起始页） */
    private val _showHome = MutableStateFlow(true)
    val showHome = _showHome.asStateFlow()
    fun setShowHome(value: Boolean) { _showHome.value = value }

    private val _resources = MutableStateFlow<List<MediaResource>>(emptyList())
    val resources = _resources.asStateFlow()

    /** 返回 true 表示是新发现的资源 */
    fun onResourceFound(resource: MediaResource): Boolean {
        if (resource.url.isBlank()) return false
        val path = resource.url.substringBefore('?')
        // 同一路径 + 同一标题视为同一资源：统计打点这类接口只会变查询串里的随机 id
        val duplicated = _resources.value.any {
            it.url == resource.url || (it.url.substringBefore('?') == path && it.title == resource.title)
        }
        if (duplicated) return false
        _resources.value = listOf(resource) + _resources.value
        return true
    }

    /** 更新嗅探到的资源大小（Range/HEAD 探测结果）。负数视为无效，忽略，避免把已知大小改回待探测 */
    fun updateResourceSize(url: String, sizeBytes: Long) {
        if (sizeBytes < 0) return
        _resources.value = _resources.value.map {
            if (it.url == url) {
                // 已拿到确切大小时不再被更小的估计值覆盖
                if (it.sizeBytes > 0 && sizeBytes == 0L) it else it.copy(sizeBytes = sizeBytes)
            } else it
        }
    }

    fun clearResources() { _resources.value = emptyList() }
    fun removeResource(url: String) {
        _resources.value = _resources.value.filterNot { it.url == url }
    }

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks = _tasks.asStateFlow()
    fun addTask(task: DownloadTask) { _tasks.value = listOf(task) + _tasks.value }
    fun updateTask(id: String, block: (DownloadTask) -> DownloadTask) {
        _tasks.value = _tasks.value.map { if (it.id == id) block(it) else it }
    }
    fun removeTask(id: String) {
        _tasks.value = _tasks.value.filterNot { it.id == id }
    }

    private val _message = MutableStateFlow("")
    val message = _message.asStateFlow()
    fun postMessage(text: String) { _message.value = text }

    /** 外部（微信/QQ 等）要求打开链接的计数，UI 据此收起浮层 */
    private val _externalOpen = MutableStateFlow(0)
    val externalOpen = _externalOpen.asStateFlow()
    fun notifyExternalOpen() { _externalOpen.value = _externalOpen.value + 1 }
}
