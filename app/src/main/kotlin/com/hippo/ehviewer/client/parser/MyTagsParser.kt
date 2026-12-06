package com.hippo.ehviewer.client.parser

import kotlinx.serialization.Serializable

/**
 * 原站 `mytags` 页面中的标签集选项。
 */
@Serializable
data class MyTagSetOption(
    val id: Int,
    val name: String,
    val selected: Boolean,
)

/**
 * 原站 `mytags` 单条云端标签规则（关注 / 屏蔽 / 权重 / 自定义高亮色）。
 */
@Serializable
data class MyTagRule(
    val tagId: Long,
    val name: String,
    val watched: Boolean,
    val hidden: Boolean,
    val colorHex: String?,
    val weight: Int,
) {
    val normalizedName: String
        get() = normalizeTagKey(name)
}

/**
 * 解析后的 `mytags` 整页数据结构（`apiUid`/`apiKey` 仅活在进程内存中，绝不落盘）。
 */
data class MyTagsPage(
    val apiUid: Long,
    val apiKey: String,
    val tagsetId: Int,
    val tagsetEnabled: Boolean,
    val tagsetColorHex: String?,
    val tagsets: List<MyTagSetOption>,
    val tags: List<MyTagRule>,
    val errorMessage: String? = null,
)

/**
 * 仅供本地磁盘缓存使用的脱敏展示模型：按账号隔离且彻底剔除 `apiUid` 与 `apiKey`。
 */
@Serializable
internal data class MyTagsDisplayCache(
    val accountKey: String,
    val tagsetId: Int,
    val tagsetEnabled: Boolean,
    val tagsetColorHex: String?,
    val tagsets: List<MyTagSetOption>,
    val tags: List<MyTagRule>,
) {
    fun toDisplayPage(): MyTagsPage = MyTagsPage(
        apiUid = -1L,
        apiKey = "",
        tagsetId = tagsetId,
        tagsetEnabled = tagsetEnabled,
        tagsetColorHex = tagsetColorHex,
        tagsets = tagsets,
        tags = tags,
    )
}

internal const val DEFAULT_MY_TAG_WEIGHT = 10

/**
 * 计算单条标签写入权重：调用方未显式传入权重时保留已有规则权重，仅新建规则时使用默认值 10。
 */
internal fun resolveUpsertWeight(existingWeight: Int?, requestedWeight: Int?): Int =
    (requestedWeight ?: existingWeight ?: DEFAULT_MY_TAG_WEIGHT).coerceIn(-99, 99)

object MyTagsParser {
    private val ApiUidRegex = Regex("""var\s+apiuid\s*=\s*(\d+)""")
    private val ApiKeyRegex = Regex("""var\s+apikey\s*=\s*["']([^"']+)["']""")
    private val TagsetVarRegex = Regex("""var\s+tagset\s*=\s*(\d+)""")
    private val SelectRegex = Regex("""<select\b([^>]*)>([\s\S]*?)</select>""", RegexOption.IGNORE_CASE)
    private val OptionRegex = Regex("""<option\b([^>]*)>([\s\S]*?)</option>""", RegexOption.IGNORE_CASE)
    private val UserTagRowRegex = Regex("""id\s*=\s*["']usertag_(\d+)["'][\s\S]*?(?=(?:id\s*=\s*["']usertag_\d+["'])|</form>|$)""", RegexOption.IGNORE_CASE)
    private val TagTitleRegex = Regex("""title\s*=\s*["']([^"']+:[^"']+)["']""", RegexOption.IGNORE_CASE)
    private val TagPreviewTextRegex = Regex("""id\s*=\s*["']tagpreview_\d+["'][^>]*>([\s\S]*?)</""", RegexOption.IGNORE_CASE)
    private val PageErrorRegex = Regex("""<(?:div|p)\b[^>]*\b(?:id\s*=\s*["']tagerr["']|class\s*=\s*["'][^"']*\bbr\b[^"']*["'])[^>]*>([\s\S]*?)</(?:div|p)>""", RegexOption.IGNORE_CASE)
    private val HtmlTagRegex = Regex("""<[^>]+>""")
    private val HexColorRegex = Regex("""^#?[0-9a-fA-F]{6}$""")

    /**
     * 严格解析 `mytags` 页面 HTML；若回包不具备合法的 `mytags` 表单或凭证特征（如 HTTP 200 错误页），返回 `null`。
     */
    fun parseStrict(html: String): MyTagsPage? {
        val apiUid = ApiUidRegex.find(html)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
        val apiKey = ApiKeyRegex.find(html)?.groupValues?.get(1).orEmpty()

        val tagsets = extractTagsets(html)
        val inputsById = buildMap<String, Map<String, String>> {
            UConfigFormParser.scanOpeningTags(html, "input").forEach { tag ->
                val id = tag.attrs["id"]?.lowercase()?.trim().orEmpty()
                if (id.isNotEmpty()) put(id, tag.attrs)
            }
        }

        val hasCredentials = apiUid > 0L && apiKey.isNotBlank()
        val hasMyTagsControls = "tagname_new" in inputsById ||
            "tagset_enable" in inputsById ||
            html.contains("usertag_action", ignoreCase = true) ||
            tagsets.isNotEmpty()
        if (!hasCredentials && !hasMyTagsControls) {
            return null
        }

        val tagsetId = TagsetVarRegex.find(html)?.groupValues?.get(1)?.toIntOrNull()
            ?: tagsets.firstOrNull { it.selected }?.id
            ?: tagsets.firstOrNull()?.id
            ?: 1

        val tagsetEnabled = inputsById["tagset_enable"]?.containsKey("checked") ?: true
        val tagsetColorHex = normalizeHexColor(inputsById["tagcolor"]?.get("value"))
        val pageError = PageErrorRegex.find(html)?.groupValues?.get(1)
            ?.let { UConfigFormParser.unescapeHtml(HtmlTagRegex.replace(it, "")).trim() }
            ?.takeIf { it.isNotEmpty() }

        val tags = mutableListOf<MyTagRule>()
        val seenIds = hashSetOf<Long>()
        UserTagRowRegex.findAll(html).forEach { match ->
            val tagId = match.groupValues[1].toLongOrNull() ?: return@forEach
            if (!seenIds.add(tagId)) return@forEach
            val rowHtml = match.value
            val rawName = TagTitleRegex.find(rowHtml)?.groupValues?.get(1)
                ?: TagPreviewTextRegex.find(rowHtml)?.groupValues?.get(1)?.let { HtmlTagRegex.replace(it, "") }
                ?: return@forEach
            val name = UConfigFormParser.unescapeHtml(rawName).trim()
            if (name.isEmpty()) return@forEach

            val watchAttrs = inputsById["tagwatch_$tagId"]
            val hideAttrs = inputsById["taghide_$tagId"]
            val colorAttrs = inputsById["tagcolor_$tagId"]
            val weightAttrs = inputsById["tagweight_$tagId"]

            val watched = watchAttrs?.containsKey("checked") == true
            val hidden = hideAttrs?.containsKey("checked") == true
            val colorHex = normalizeHexColor(colorAttrs?.get("value"))
            val weight = weightAttrs?.get("value")?.trim()?.toIntOrNull()?.coerceIn(-99, 99) ?: DEFAULT_MY_TAG_WEIGHT

            tags += MyTagRule(
                tagId = tagId,
                name = name,
                watched = watched,
                hidden = hidden,
                colorHex = colorHex,
                weight = weight,
            )
        }

        return MyTagsPage(
            apiUid = apiUid,
            apiKey = apiKey,
            tagsetId = tagsetId,
            tagsetEnabled = tagsetEnabled,
            tagsetColorHex = tagsetColorHex,
            tagsets = tagsets,
            tags = tags,
            errorMessage = pageError,
        )
    }

    /**
     * 兼容调用入口：对非合法页面仍返回 `null` 交由上层显式报错，绝不把错误页静默降级为空规则。
     */
    fun parse(html: String): MyTagsPage =
        parseStrict(html) ?: throw IllegalStateException("Invalid My Tags HTML response")

    /**
     * 校验新增标签后的返回页是否属于目标 Tagset 且确实包含刚新增的标签与预期状态。
     */
    internal fun verifyAddResult(
        page: MyTagsPage,
        expectedTagsetId: Int,
        tagName: String,
        expectedWatched: Boolean,
        expectedHidden: Boolean,
    ): String? {
        if (!page.errorMessage.isNullOrBlank()) return page.errorMessage
        if (expectedTagsetId > 0 && page.tagsetId != expectedTagsetId) {
            return "Tagset mismatch: expected $expectedTagsetId, got ${page.tagsetId}"
        }
        val key = normalizeTagKey(tagName)
        val added = page.tags.firstOrNull { it.normalizedName == key }
            ?: return "Tag '$tagName' was not saved on server"
        if (added.watched != expectedWatched || added.hidden != expectedHidden) {
            return "Tag '$tagName' flags were not applied on server"
        }
        return null
    }

    /**
     * 校验删除标签后的返回页是否属于目标 Tagset 且目标 `tagId` 已移除。
     */
    internal fun verifyDeleteResult(
        page: MyTagsPage,
        expectedTagsetId: Int,
        deletedTagId: Long,
    ): String? {
        if (!page.errorMessage.isNullOrBlank()) return page.errorMessage
        if (expectedTagsetId > 0 && page.tagsetId != expectedTagsetId) {
            return "Tagset mismatch: expected $expectedTagsetId, got ${page.tagsetId}"
        }
        if (page.tags.any { it.tagId == deletedTagId }) {
            return "Tag #$deletedTagId was not deleted on server"
        }
        return null
    }

    /**
     * 校验标签集设置更新后的返回页是否确实生效。
     */
    internal fun verifyTagSetUpdateResult(
        page: MyTagsPage,
        expectedTagsetId: Int,
        expectedEnabled: Boolean,
        expectedColorHex: String?,
    ): String? {
        if (!page.errorMessage.isNullOrBlank()) return page.errorMessage
        if (expectedTagsetId > 0 && page.tagsetId != expectedTagsetId) {
            return "Tagset mismatch: expected $expectedTagsetId, got ${page.tagsetId}"
        }
        if (page.tagsetEnabled != expectedEnabled) {
            return "Tagset enable state was not applied on server"
        }
        val normalizedExpectedColor = normalizeHexColor(expectedColorHex)
        if (normalizedExpectedColor != null && page.tagsetColorHex != normalizedExpectedColor) {
            return "Tagset color was not applied on server"
        }
        return null
    }

    private fun extractTagsets(html: String): List<MyTagSetOption> {
        SelectRegex.findAll(html).forEach { match ->
            val selectAttrs = match.groupValues[1]
            val body = match.groupValues[2]
            if (selectAttrs.contains("tagset", ignoreCase = true) || body.contains("Tagset", ignoreCase = true)) {
                val options = OptionRegex.findAll(body).mapNotNull { optMatch ->
                    val attrs = UConfigFormParser.parseAttributes(optMatch.groupValues[1])
                    val id = attrs["value"]?.toIntOrNull() ?: return@mapNotNull null
                    val label = UConfigFormParser.unescapeHtml(HtmlTagRegex.replace(optMatch.groupValues[2], "")).trim()
                    MyTagSetOption(
                        id = id,
                        name = label.ifEmpty { "Tagset #$id" },
                        selected = attrs.containsKey("selected"),
                    )
                }.toList()
                if (options.isNotEmpty()) return options
            }
        }
        return emptyList()
    }

    fun normalizeHexColor(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || !HexColorRegex.matches(trimmed)) return null
        return if (trimmed.startsWith('#')) trimmed.uppercase() else "#${trimmed.uppercase()}"
    }

    fun parseColorArgbOrNull(raw: String?): Int? {
        val normalized = normalizeHexColor(raw) ?: return null
        val rgb = normalized.substring(1).toIntOrNull(16) ?: return null
        return (0xFF shl 24) or rgb
    }

    /**
     * 根据背景色相对亮度自动返回高对比度的纯黑或纯白文字 ARGB 色值。
     */
    fun contrastTextArgb(backgroundArgb: Int): Int {
        val r = (backgroundArgb shr 16) and 0xFF
        val g = (backgroundArgb shr 8) and 0xFF
        val b = backgroundArgb and 0xFF
        val luminance = 0.299 * r + 0.587 * g + 0.114 * b
        return if (luminance > 155.0) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()
    }
}

/**
 * 规范化标签键，统一大小写与多余空白，便于画廊标签与 `My Tags` 缓存精准匹配。
 */
internal fun normalizeTagKey(tag: String): String = tag.trim().lowercase()

/**
 * 从画廊 `simpleTags` 中按最高权重匹配已关注标签的高亮色（若单条未设色则回退使用 Tagset 默认色）。
 */
internal fun resolveHighlightColorHex(
    simpleTags: List<String>?,
    rulesByKey: Map<String, MyTagRule>,
    defaultTagsetColorHex: String? = null,
): String? {
    if (simpleTags.isNullOrEmpty() || rulesByKey.isEmpty()) return null
    var bestWeight = Int.MIN_VALUE
    var bestColor: String? = null
    simpleTags.forEach { raw ->
        val rule = rulesByKey[normalizeTagKey(raw)] ?: return@forEach
        if (!rule.watched) return@forEach
        val color = rule.colorHex ?: defaultTagsetColorHex ?: return@forEach
        if (rule.weight >= bestWeight) {
            bestWeight = rule.weight
            bestColor = color
        }
    }
    return bestColor
}
