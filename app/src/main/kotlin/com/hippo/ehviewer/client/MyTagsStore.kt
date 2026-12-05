package com.hippo.ehviewer.client

import com.ehviewer.core.util.logcat
import com.hippo.ehviewer.client.parser.MyTagRule
import com.hippo.ehviewer.client.parser.MyTagsPage
import com.hippo.ehviewer.client.parser.normalizeTagKey
import com.hippo.ehviewer.client.parser.resolveHighlightColorHex
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import moe.tarsin.coroutines.runSuspendCatching
import splitties.init.appCtx

/**
 * 云端「我的标签（My Tags）」本地持久化缓存与写操作协调器（使用轻量 JSON 文件，零 Room Schema 侵入）。
 *
 * 为原生 `MyTagsScreen`、启动自动预热、画廊详情页一键关注/屏蔽以及画廊标签/卡片高亮色提供单一响应式数据源。
 */
object MyTagsStore {
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private const val CACHE_FILE_NAME = "my_tags_cache.json"
    private const val PRELOAD_MIN_INTERVAL_MS = 10 * 60 * 1000L

    @Volatile
    private var diskLoaded = false

    @Volatile
    private var lastNetworkRefreshMs = 0L

    private val _pageFlow = MutableStateFlow<MyTagsPage?>(null)
    val pageFlow: StateFlow<MyTagsPage?> = _pageFlow.asStateFlow()

    private val _rulesFlow = MutableStateFlow<Map<String, MyTagRule>>(emptyMap())
    val rulesFlow: StateFlow<Map<String, MyTagRule>> = _rulesFlow.asStateFlow()

    private fun cacheFile(): File = File(appCtx.filesDir, CACHE_FILE_NAME)

    internal fun encodePageToJson(page: MyTagsPage): String = json.encodeToString(MyTagsPage.serializer(), page)

    internal fun decodePageFromJson(raw: String): MyTagsPage? = runCatching {
        json.decodeFromString(MyTagsPage.serializer(), raw)
    }.getOrNull()

    private fun updateCache(page: MyTagsPage, persist: Boolean = true) {
        _pageFlow.value = page
        _rulesFlow.value = page.tags.associateBy { it.normalizedName }
        if (persist) {
            runCatching {
                cacheFile().writeText(encodePageToJson(page))
            }.onFailure { logcat(it) }
        }
    }

    fun clear() {
        diskLoaded = false
        lastNetworkRefreshMs = 0L
        _pageFlow.value = null
        _rulesFlow.value = emptyMap()
        runCatching { cacheFile().delete() }
    }

    /**
     * 启动时先秒读本地缓存让标签高亮色即时生效，再在有网且距上次同步足够久时静默刷新云端最新规则。
     */
    suspend fun preloadOnStart(allowNetwork: Boolean) {
        mutex.withLock {
            if (!diskLoaded) {
                diskLoaded = true
                runCatching {
                    val file = cacheFile()
                    if (file.isFile) {
                        decodePageFromJson(file.readText())?.let { cached ->
                            updateCache(cached, persist = false)
                        }
                    }
                }.onFailure { logcat(it) }
            }
        }
        if (!allowNetwork) return
        val now = System.currentTimeMillis()
        if (now - lastNetworkRefreshMs < PRELOAD_MIN_INTERVAL_MS && _pageFlow.value != null) return
        runSuspendCatching {
            refresh()
        }.onFailure { logcat(it) }
    }

    suspend fun refresh(tagsetId: Int? = null): MyTagsPage = mutex.withLock {
        val page = EhEngine.getMyTags(tagsetId ?: _pageFlow.value?.tagsetId)
        lastNetworkRefreshMs = System.currentTimeMillis()
        diskLoaded = true
        updateCache(page)
        page
    }

    /**
     * 更新当前 Tagset 的启用开关、默认高亮色与可选名称，同步云端并刷新本地缓存。
     */
    suspend fun updateTagSetSettings(
        enabled: Boolean,
        colorHex: String?,
        renameTo: String? = null,
    ): MyTagsPage = mutex.withLock {
        val currentPage = _pageFlow.value ?: EhEngine.getMyTags().also(::updateCache)
        val refreshed = EhEngine.saveMyTagSetSettings(
            tagsetId = currentPage.tagsetId,
            enabled = enabled,
            colorHex = colorHex,
            renameTo = renameTo,
        )
        lastNetworkRefreshMs = System.currentTimeMillis()
        updateCache(refreshed)
        refreshed
    }

    /**
     * 新增或更新单条云端标签规则；若当前已存在则走 `api.php` `setusertag` 更新，否则提交新增表单。
     */
    suspend fun upsertTag(
        tagName: String,
        watched: Boolean,
        hidden: Boolean,
        colorHex: String? = null,
        weight: Int = 10,
    ): MyTagsPage = mutex.withLock {
        val currentPage = _pageFlow.value ?: EhEngine.getMyTags().also(::updateCache)
        val normalized = normalizeTagKey(tagName)
        val existing = currentPage.tags.firstOrNull { it.normalizedName == normalized }
        val updatedPage = if (existing != null && currentPage.apiUid > 0 && currentPage.apiKey.isNotBlank()) {
            EhEngine.updateMyTag(
                apiUid = currentPage.apiUid,
                apiKey = currentPage.apiKey,
                tagId = existing.tagId,
                watched = watched,
                hidden = hidden,
                colorHex = colorHex ?: existing.colorHex,
                weight = weight,
            )
            EhEngine.getMyTags(currentPage.tagsetId)
        } else {
            EhEngine.addMyTag(
                tagsetId = currentPage.tagsetId,
                tagName = tagName.trim(),
                watched = watched,
                hidden = hidden,
                colorHex = colorHex,
                weight = weight,
            )
        }
        lastNetworkRefreshMs = System.currentTimeMillis()
        updateCache(updatedPage)
        updatedPage
    }

    suspend fun updateExistingTag(
        tagId: Long,
        watched: Boolean,
        hidden: Boolean,
        colorHex: String?,
        weight: Int,
    ): MyTagsPage = mutex.withLock {
        val currentPage = _pageFlow.value ?: EhEngine.getMyTags().also(::updateCache)
        EhEngine.updateMyTag(
            apiUid = currentPage.apiUid,
            apiKey = currentPage.apiKey,
            tagId = tagId,
            watched = watched,
            hidden = hidden,
            colorHex = colorHex,
            weight = weight,
        )
        val refreshed = EhEngine.getMyTags(currentPage.tagsetId)
        lastNetworkRefreshMs = System.currentTimeMillis()
        updateCache(refreshed)
        refreshed
    }

    suspend fun deleteTag(tagId: Long): MyTagsPage = mutex.withLock {
        val currentPage = _pageFlow.value ?: EhEngine.getMyTags().also(::updateCache)
        val refreshed = EhEngine.deleteMyTag(currentPage.tagsetId, tagId)
        lastNetworkRefreshMs = System.currentTimeMillis()
        updateCache(refreshed)
        refreshed
    }

    fun highlightColorForGallery(simpleTags: List<String>?): String? {
        val page = _pageFlow.value ?: return null
        if (!page.tagsetEnabled) return null
        return resolveHighlightColorHex(
            simpleTags = simpleTags,
            rulesByKey = _rulesFlow.value,
            defaultTagsetColorHex = page.tagsetColorHex,
        )
    }
}
