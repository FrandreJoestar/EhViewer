package com.hippo.ehviewer.client

import com.hippo.ehviewer.client.parser.MyTagRule
import com.hippo.ehviewer.client.parser.MyTagsPage
import com.hippo.ehviewer.client.parser.normalizeTagKey
import com.hippo.ehviewer.client.parser.resolveHighlightColorHex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 云端「我的标签（My Tags）」进程内状态缓存与写操作协调器（零 Room Schema 侵入）。
 *
 * 为原生 `MyTagsScreen`、画廊详情页一键关注/屏蔽以及画廊标签/卡片高亮色提供单一响应式数据源。
 */
object MyTagsStore {
    private val mutex = Mutex()

    private val _pageFlow = MutableStateFlow<MyTagsPage?>(null)
    val pageFlow: StateFlow<MyTagsPage?> = _pageFlow.asStateFlow()

    private val _rulesFlow = MutableStateFlow<Map<String, MyTagRule>>(emptyMap())
    val rulesFlow: StateFlow<Map<String, MyTagRule>> = _rulesFlow.asStateFlow()

    private fun updateCache(page: MyTagsPage) {
        _pageFlow.value = page
        _rulesFlow.value = page.tags.associateBy { it.normalizedName }
    }

    fun clear() {
        _pageFlow.value = null
        _rulesFlow.value = emptyMap()
    }

    suspend fun refresh(tagsetId: Int? = null): MyTagsPage = mutex.withLock {
        val page = EhEngine.getMyTags(tagsetId ?: _pageFlow.value?.tagsetId)
        updateCache(page)
        page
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
        updateCache(refreshed)
        refreshed
    }

    suspend fun deleteTag(tagId: Long): MyTagsPage = mutex.withLock {
        val currentPage = _pageFlow.value ?: EhEngine.getMyTags().also(::updateCache)
        val refreshed = EhEngine.deleteMyTag(currentPage.tagsetId, tagId)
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
