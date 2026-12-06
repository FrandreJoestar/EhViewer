package com.hippo.ehviewer.client

import com.ehviewer.core.network.EhCookieStore
import com.ehviewer.core.util.logcat
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.parser.MyTagRule
import com.hippo.ehviewer.client.parser.MyTagsDisplayCache
import com.hippo.ehviewer.client.parser.MyTagsPage
import com.hippo.ehviewer.client.parser.normalizeTagKey
import com.hippo.ehviewer.client.parser.resolveHighlightColorHex
import com.hippo.ehviewer.client.parser.resolveUpsertWeight
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import moe.tarsin.coroutines.runSuspendCatching
import splitties.init.appCtx

/**
 * 云端「我的标签（My Tags）」本地展示缓存与写操作协调器（零 Room Schema 侵入）。
 *
 * 安全设计：
 * 1. 磁盘缓存仅保存按账号隔离的脱敏展示数据（`MyTagsDisplayCache`），绝不落盘 `apiUid` 与 `apiKey`；
 * 2. 维护单调递增会话代次 `sessionGeneration`，登出或切账号时立即使所有在途网络请求失效，
 *    旧会话回包绝不会写回内存或覆盖磁盘。
 */
object MyTagsStore {
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private const val LEGACY_CACHE_FILE_NAME = "my_tags_cache.json"
    private const val CACHE_FILE_PREFIX = "my_tags_display_"
    private const val PRELOAD_MIN_INTERVAL_MS = 10 * 60 * 1000L

    private val sessionGeneration = AtomicLong(0L)

    @Volatile
    private var loadedAccountKey: String? = null

    @Volatile
    private var lastNetworkRefreshMs = 0L

    private val _pageFlow = MutableStateFlow<MyTagsPage?>(null)
    val pageFlow: StateFlow<MyTagsPage?> = _pageFlow.asStateFlow()

    private val _rulesFlow = MutableStateFlow<Map<String, MyTagRule>>(emptyMap())
    val rulesFlow: StateFlow<Map<String, MyTagRule>> = _rulesFlow.asStateFlow()

    /**
     * 优先使用 `ipb_member_id`（账号不可变数字 ID）隔离缓存，缺失时回退至用户名。
     */
    private fun currentAccountKey(): String? {
        if (!Settings.hasSignedIn.value) return null
        val memberId = runCatching {
            EhCookieStore.getIdentityCookies()
                .firstOrNull { (k, _) -> k.equals("ipb_member_id", ignoreCase = true) }
                ?.second
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }.getOrNull()
        if (memberId != null) return "uid_$memberId"
        val display = Settings.displayName.value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return "name_${display.hashCode()}"
    }

    private fun cacheFileFor(accountKey: String): File {
        val safeKey = accountKey.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(appCtx.filesDir, "$CACHE_FILE_PREFIX$safeKey.json")
    }

    private fun legacyCacheFile(): File = File(appCtx.filesDir, LEGACY_CACHE_FILE_NAME)

    internal fun encodeDisplayCacheToJson(accountKey: String, page: MyTagsPage): String {
        val payload = MyTagsDisplayCache(
            accountKey = accountKey,
            tagsetId = page.tagsetId,
            tagsetEnabled = page.tagsetEnabled,
            tagsetColorHex = page.tagsetColorHex,
            tagsets = page.tagsets,
            tags = page.tags,
        )
        return json.encodeToString(MyTagsDisplayCache.serializer(), payload)
    }

    internal fun decodeDisplayCacheFromJson(raw: String, expectedAccountKey: String): MyTagsPage? = runCatching {
        val cache = json.decodeFromString(MyTagsDisplayCache.serializer(), raw)
        if (cache.accountKey != expectedAccountKey) return null
        cache.toDisplayPage()
    }.getOrNull()

    /**
     * 仅在当前会话代次与登录账号仍与请求发起时一致时，才发布到内存并落盘脱敏展示数据。
     */
    private fun commitIfSessionCurrent(
        startGen: Long,
        accountKey: String?,
        page: MyTagsPage,
        persist: Boolean,
    ): Boolean {
        if (!isSessionStillValid(startGen, accountKey)) return false
        _pageFlow.value = page
        _rulesFlow.value = page.tags.associateBy { it.normalizedName }
        loadedAccountKey = accountKey
        if (persist && accountKey != null) {
            runCatching {
                legacyCacheFile().takeIf { it.exists() }?.delete()
                cacheFileFor(accountKey).writeText(encodeDisplayCacheToJson(accountKey, page))
            }.onFailure { logcat(it) }
        }
        return true
    }

    private fun isSessionStillValid(startGen: Long, expectedAccountKey: String?): Boolean {
        if (sessionGeneration.get() != startGen) return false
        if (!Settings.hasSignedIn.value) return false
        val nowAccount = currentAccountKey()
        if (expectedAccountKey != null && nowAccount != expectedAccountKey) return false
        return true
    }

    fun clear() {
        sessionGeneration.incrementAndGet()
        loadedAccountKey = null
        lastNetworkRefreshMs = 0L
        _pageFlow.value = null
        _rulesFlow.value = emptyMap()
        runCatching {
            legacyCacheFile().takeIf { it.exists() }?.delete()
            appCtx.filesDir?.listFiles { file ->
                file.name.startsWith(CACHE_FILE_PREFIX) && file.name.endsWith(".json")
            }?.forEach { it.delete() }
        }
    }

    /**
     * 启动时先秒读当前账号专属脱敏缓存让高亮色即时生效，再在有网且距上次同步足够久时静默刷新云端规则。
     */
    suspend fun preloadOnStart(allowNetwork: Boolean) {
        val startGen = sessionGeneration.get()
        val accountKey = currentAccountKey() ?: return
        mutex.withLock {
            if (!isSessionStillValid(startGen, accountKey)) return
            // 清理早期版本遗留的不区分账号且含凭证的旧缓存文件
            runCatching { legacyCacheFile().takeIf { it.exists() }?.delete() }
            if (loadedAccountKey != accountKey) {
                loadedAccountKey = accountKey
                runCatching {
                    val file = cacheFileFor(accountKey)
                    if (file.isFile) {
                        decodeDisplayCacheFromJson(file.readText(), accountKey)?.let { cached ->
                            commitIfSessionCurrent(startGen, accountKey, cached, persist = false)
                        }
                    }
                }.onFailure { logcat(it) }
            }
        }
        if (!allowNetwork) return
        val now = System.currentTimeMillis()
        if (now - lastNetworkRefreshMs < PRELOAD_MIN_INTERVAL_MS && _pageFlow.value != null && loadedAccountKey == accountKey) {
            return
        }
        runSuspendCatching {
            refresh()
        }.onFailure { logcat(it) }
    }

    suspend fun refresh(tagsetId: Int? = null): MyTagsPage {
        val startGen = sessionGeneration.get()
        val accountKey = currentAccountKey()
        val targetTagset = tagsetId ?: _pageFlow.value?.tagsetId
        val page = EhEngine.getMyTags(targetTagset)
        mutex.withLock {
            if (commitIfSessionCurrent(startGen, accountKey, page, persist = true)) {
                lastNetworkRefreshMs = System.currentTimeMillis()
            }
        }
        return page
    }

    private suspend fun ensureFreshLivePage(startGen: Long, accountKey: String?): MyTagsPage {
        val cached = _pageFlow.value
        if (cached != null && cached.apiUid > 0L && cached.apiKey.isNotBlank() && isSessionStillValid(startGen, accountKey)) {
            return cached
        }
        val fetched = EhEngine.getMyTags(cached?.tagsetId)
        commitIfSessionCurrent(startGen, accountKey, fetched, persist = true)
        return fetched
    }

    /**
     * 更新当前 Tagset 的启用开关、默认高亮色与可选名称，同步云端并刷新本地缓存。
     */
    suspend fun updateTagSetSettings(
        enabled: Boolean,
        colorHex: String?,
        renameTo: String? = null,
    ): MyTagsPage = mutex.withLock {
        val startGen = sessionGeneration.get()
        val accountKey = currentAccountKey()
        val currentPage = ensureFreshLivePage(startGen, accountKey)
        val refreshed = EhEngine.saveMyTagSetSettings(
            tagsetId = currentPage.tagsetId,
            enabled = enabled,
            colorHex = colorHex,
            renameTo = renameTo,
        )
        if (commitIfSessionCurrent(startGen, accountKey, refreshed, persist = true)) {
            lastNetworkRefreshMs = System.currentTimeMillis()
        }
        refreshed
    }

    /**
     * 新增或更新单条云端标签规则；未传入 `weight` 时保留已有规则的自定义权重，仅新建规则时默认 10。
     */
    suspend fun upsertTag(
        tagName: String,
        watched: Boolean,
        hidden: Boolean,
        colorHex: String? = null,
        weight: Int? = null,
    ): MyTagsPage = mutex.withLock {
        val startGen = sessionGeneration.get()
        val accountKey = currentAccountKey()
        val currentPage = ensureFreshLivePage(startGen, accountKey)
        val normalized = normalizeTagKey(tagName)
        val existing = currentPage.tags.firstOrNull { it.normalizedName == normalized }
        val effectiveWeight = resolveUpsertWeight(existingWeight = existing?.weight, requestedWeight = weight)
        val updatedPage = if (existing != null && currentPage.apiUid > 0 && currentPage.apiKey.isNotBlank()) {
            EhEngine.updateMyTag(
                apiUid = currentPage.apiUid,
                apiKey = currentPage.apiKey,
                tagId = existing.tagId,
                watched = watched,
                hidden = hidden,
                colorHex = colorHex ?: existing.colorHex,
                weight = effectiveWeight,
            )
            EhEngine.getMyTags(currentPage.tagsetId)
        } else {
            EhEngine.addMyTag(
                tagsetId = currentPage.tagsetId,
                tagName = tagName.trim(),
                watched = watched,
                hidden = hidden,
                colorHex = colorHex,
                weight = effectiveWeight,
            )
        }
        if (commitIfSessionCurrent(startGen, accountKey, updatedPage, persist = true)) {
            lastNetworkRefreshMs = System.currentTimeMillis()
        }
        updatedPage
    }

    suspend fun updateExistingTag(
        tagId: Long,
        watched: Boolean,
        hidden: Boolean,
        colorHex: String?,
        weight: Int,
    ): MyTagsPage = mutex.withLock {
        val startGen = sessionGeneration.get()
        val accountKey = currentAccountKey()
        val currentPage = ensureFreshLivePage(startGen, accountKey)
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
        if (commitIfSessionCurrent(startGen, accountKey, refreshed, persist = true)) {
            lastNetworkRefreshMs = System.currentTimeMillis()
        }
        refreshed
    }

    suspend fun deleteTag(tagId: Long): MyTagsPage = mutex.withLock {
        val startGen = sessionGeneration.get()
        val accountKey = currentAccountKey()
        val currentPage = ensureFreshLivePage(startGen, accountKey)
        val refreshed = EhEngine.deleteMyTag(currentPage.tagsetId, tagId)
        if (commitIfSessionCurrent(startGen, accountKey, refreshed, persist = true)) {
            lastNetworkRefreshMs = System.currentTimeMillis()
        }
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
