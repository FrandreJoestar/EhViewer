package com.hippo.ehviewer.client.parser

import com.ehviewer.core.util.unescapeXml

/**
 * 原站 `uconfig.php` 单选按钮选项元数据。
 */
data class UConfigRadioOption(
    val value: String,
    val id: String?,
    val label: String,
    val checked: Boolean,
    val disabled: Boolean,
)

/**
 * 原站 `uconfig.php` 下拉框选项元数据。
 */
data class UConfigSelectOption(
    val value: String,
    val label: String,
    val selected: Boolean,
    val disabled: Boolean = false,
)

/**
 * 原站 `uconfig.php` 复选框控件元数据（用于排除语言 `xl_*` 等项）。
 */
data class UConfigCheckboxOption(
    val name: String,
    val value: String,
    val id: String?,
    val label: String,
    val checked: Boolean,
    val disabled: Boolean,
)

/**
 * 从 `uconfig.php` 解析出的全量表单快照。
 *
 * `rawFields` 完整保留主表单中的所有已激活控件，提交时只局部覆盖用户改过的项，
 * 避免原站将未提交的 checkbox/text 字段重置为默认值。
 */
data class UConfigSnapshot(
    val profileName: String?,
    val profiles: List<UConfigSelectOption> = emptyList(),
    val selectedProfileValue: String? = null,
    val rawFields: List<Pair<String, String>>,
    val radioGroups: Map<String, List<UConfigRadioOption>>,
    val selectFields: Map<String, List<UConfigSelectOption>>,
    val checkboxFields: Map<String, UConfigCheckboxOption>,
    val textAreas: Map<String, String>,
    val favoriteCategories: List<String>,
) {
    fun currentValue(name: String): String = rawFields.lastOrNull { it.first == name }?.second.orEmpty()

    val excludedLanguageCheckboxes: List<UConfigCheckboxOption>
        get() = checkboxFields.values.filter { it.name.startsWith("xl_") }
}

/**
 * 原生网站设置界面对全量表单快照的局部改动集合。
 */
data class UConfigOverrides(
    val singleValues: Map<String, String> = emptyMap(),
    val checkboxValues: Map<String, Boolean> = emptyMap(),
)

/**
 * 引号感知的 HTML 开标签扫描结果。
 */
internal data class HtmlOpeningTag(
    val startIndex: Int,
    val endIndex: Int,
    val attrs: Map<String, String>,
    val selfClosing: Boolean,
)

/**
 * 引号感知的成对 HTML 元素扫描结果。
 */
internal data class HtmlElement(
    val openTag: HtmlOpeningTag,
    val innerHtml: String,
    val closeEndIndex: Int,
)

/**
 * 仅移除已被本次提交确认的局部修改；保存期间用户新编辑的字段（值已变化或未包含在本次提交中）必须保留。
 */
internal fun <K, V> clearConfirmedOverrides(
    current: MutableMap<K, V>,
    submitted: Map<K, V>,
) {
    submitted.forEach { (key, submittedValue) ->
        if (current[key] == submittedValue) {
            current.remove(key)
        }
    }
}

object UConfigFormParser {
    private val HtmlTagRegex = Regex("""<[^>]+>""")
    private val WhitespaceRegex = Regex("""\s+""")
    private val NumericEntityRegex = Regex("""&#(?:x([0-9a-fA-F]+)|(\d+));""")

    /**
     * 解析 `uconfig.php` 整页 HTML，提取主设置表单快照与当前激活 Profile 名称。
     * 若页面不包含主设置表单，或存在无法可靠解析的畸形表单标签（如未闭合引号/标签），返回 `null` 以便回退网页版。
     */
    fun parse(html: String): UConfigSnapshot? {
        val forms = scanPairedElementsStrict(html, "form") ?: return null
        if (forms.isEmpty()) return null

        val profiles = extractProfiles(html)
        val selectedProfile = profiles.firstOrNull { it.selected && !it.disabled }
            ?: profiles.firstOrNull { !it.disabled }
            ?: profiles.firstOrNull()
        val profileName = selectedProfile?.label

        // 优先命中包含分辨率字段 xr 或提交按钮 apply 的主设置表单，避开顶部独立 Profile 管理表单
        val mainFormElement = forms.firstOrNull { form ->
            val inputs = scanOpeningTagsStrict(form.innerHtml, "input") ?: return null
            inputs.any { tag ->
                val name = tag.attrs["name"]?.trim().orEmpty()
                name.equals("xr", ignoreCase = true) || name.equals("apply", ignoreCase = true)
            }
        } ?: return null
        val mainForm = mainFormElement.innerHtml

        val mainInputs = scanOpeningTagsStrict(mainForm, "input") ?: return null
        val mainSelects = scanPairedElementsStrict(mainForm, "select") ?: return null
        val mainTextAreas = scanPairedElementsStrict(mainForm, "textarea") ?: return null
        val mainLabels = scanPairedElementsStrict(mainForm, "label") ?: emptyList()
        val disabledFieldsetRanges = findDisabledFieldsetRanges(mainForm)

        val labelByFor = buildMap {
            mainLabels.forEach { labelEl ->
                val forId = labelEl.openTag.attrs["for"]?.trim().orEmpty()
                val text = cleanText(labelEl.innerHtml)
                if (forId.isNotEmpty() && text.isNotEmpty()) {
                    put(forId, text)
                }
            }
        }

        val rawFields = mutableListOf<Pair<String, String>>()
        val radioGroups = linkedMapOf<String, MutableList<UConfigRadioOption>>()
        val selectFields = linkedMapOf<String, List<UConfigSelectOption>>()
        val checkboxFields = linkedMapOf<String, UConfigCheckboxOption>()
        val textAreas = linkedMapOf<String, String>()

        mainInputs.forEach { tag ->
            val attrs = tag.attrs
            val name = attrs["name"]?.trim().orEmpty()
            if (name.isEmpty()) return@forEach
            val type = attrs["type"]?.lowercase()?.trim().orEmpty().ifEmpty { "text" }
            if (type in NonDataInputTypes) return@forEach

            val value = unescapeHtml(attrs["value"].orEmpty())
            val id = attrs["id"]?.trim()?.takeIf { it.isNotEmpty() }
            val checked = attrs.containsKey("checked")
            val disabled = attrs.containsKey("disabled") || isInsideDisabledFieldset(tag.startIndex, disabledFieldsetRanges)

            when (type) {
                "radio" -> {
                    val label = id?.let { labelByFor[it] } ?: value
                    val list = radioGroups.getOrPut(name) { mutableListOf() }
                    list += UConfigRadioOption(
                        value = value,
                        id = id,
                        label = label,
                        checked = checked,
                        disabled = disabled,
                    )
                    // 严格遵循浏览器表单提交规范：禁用控件即便带 checked 也不得提交
                    if (checked && !disabled) {
                        rawFields += name to value
                    }
                }
                "checkbox" -> {
                    val effectiveValue = value.ifEmpty { "on" }
                    val label = id?.let { labelByFor[it] } ?: describeExcludedLanguage(name) ?: name
                    checkboxFields[name] = UConfigCheckboxOption(
                        name = name,
                        value = effectiveValue,
                        id = id,
                        label = label,
                        checked = checked,
                        disabled = disabled,
                    )
                    if (checked && !disabled) {
                        rawFields += name to effectiveValue
                    }
                }
                else -> {
                    if (!disabled) {
                        rawFields += name to value
                    }
                }
            }
        }

        mainSelects.forEach { selectEl ->
            val attrs = selectEl.openTag.attrs
            val name = attrs["name"]?.trim().orEmpty()
            if (name.isEmpty()) return@forEach
            val selectDisabled = attrs.containsKey("disabled") ||
                isInsideDisabledFieldset(selectEl.openTag.startIndex, disabledFieldsetRanges)
            val isMultiple = attrs.containsKey("multiple")
            val options = extractSelectOptions(selectEl.innerHtml, parentDisabled = selectDisabled)
            if (options.isNotEmpty()) {
                selectFields[name] = options
                if (!selectDisabled) {
                    if (isMultiple) {
                        options.filter { it.selected && !it.disabled }.forEach { opt ->
                            rawFields += name to opt.value
                        }
                    } else {
                        val selectedOption = options.lastOrNull { it.selected && !it.disabled }
                            ?: options.firstOrNull { !it.disabled }
                        if (selectedOption != null) {
                            rawFields += name to selectedOption.value
                        }
                    }
                }
            }
        }

        mainTextAreas.forEach { areaEl ->
            val attrs = areaEl.openTag.attrs
            val name = attrs["name"]?.trim().orEmpty()
            if (name.isEmpty()) return@forEach
            val disabled = attrs.containsKey("disabled") ||
                isInsideDisabledFieldset(areaEl.openTag.startIndex, disabledFieldsetRanges)
            val content = unescapeHtml(areaEl.innerHtml)
            textAreas[name] = content
            if (!disabled) {
                rawFields += name to content
            }
        }

        val favCategories = (0..9).map { idx ->
            rawFields.lastOrNull { it.first == "favorite_$idx" }?.second.orEmpty()
        }

        return UConfigSnapshot(
            profileName = profileName,
            profiles = profiles,
            selectedProfileValue = selectedProfile?.value,
            rawFields = rawFields,
            radioGroups = radioGroups,
            selectFields = selectFields,
            checkboxFields = checkboxFields,
            textAreas = textAreas,
            favoriteCategories = favCategories,
        )
    }

    /**
     * 基于原始全量快照合并局部改动，生成安全的全量 POST 表单参数，保证未知字段原样回传不被清零，
     * 并二次过滤任何被服务端标记为 disabled 的控件。
     */
    fun buildPostParams(
        snapshot: UConfigSnapshot,
        overrides: UConfigOverrides,
    ): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        val validSingleOverrides = overrides.singleValues.filter { (key, value) ->
            val radioGroup = snapshot.radioGroups[key]
            val selectOptions = snapshot.selectFields[key]
            when {
                radioGroup != null -> radioGroup.none { it.value == value && it.disabled }
                selectOptions != null -> selectOptions.none { it.value == value && it.disabled }
                else -> true
            }
        }
        val validCheckboxOverrides = overrides.checkboxValues.filterKeys { key ->
            snapshot.checkboxFields[key]?.disabled != true
        }
        val overriddenSingleKeys = validSingleOverrides.keys
        val overriddenCheckboxKeys = validCheckboxOverrides.keys
        val emittedSingleKeys = hashSetOf<String>()

        snapshot.rawFields.forEach { (key, value) ->
            when {
                key == "apply" -> Unit
                key in overriddenSingleKeys -> {
                    if (emittedSingleKeys.add(key)) {
                        result += key to validSingleOverrides.getValue(key)
                    }
                }
                key in overriddenCheckboxKeys -> {
                    // 复选框改由下方 overrides 统一决定是否输出
                }
                else -> {
                    result += key to value
                }
            }
        }

        validSingleOverrides.forEach { (key, value) ->
            if (emittedSingleKeys.add(key)) {
                result += key to value
            }
        }

        validCheckboxOverrides.forEach { (key, checked) ->
            if (checked) {
                val submitValue = snapshot.checkboxFields[key]?.value?.ifEmpty { "on" } ?: "on"
                result += key to submitValue
            }
        }

        result += "apply" to "Apply"
        return result
    }

    /**
     * 构造切换原站配置档（Profile）的表单参数。
     */
    fun buildSwitchProfileParams(profileId: String): List<Pair<String, String>> = listOf(
        "profile_set" to profileId,
        "profile_action" to "select",
    )

    private fun extractProfiles(html: String): List<UConfigSelectOption> {
        val selects = scanPairedElements(html, "select")
        selects.forEach { selectEl ->
            if (selectEl.openTag.attrs["name"]?.equals("profile_set", ignoreCase = true) == true) {
                val selectDisabled = selectEl.openTag.attrs.containsKey("disabled")
                return extractSelectOptions(selectEl.innerHtml, parentDisabled = selectDisabled)
            }
        }
        return emptyList()
    }

    private fun extractSelectOptions(selectBody: String, parentDisabled: Boolean): List<UConfigSelectOption> {
        val openTags = scanOpeningTags(selectBody, "option")
        if (openTags.isEmpty()) return emptyList()
        return openTags.mapIndexed { idx, openTag ->
            val nextStart = openTags.getOrNull(idx + 1)?.startIndex ?: selectBody.length
            val closeIdx = findClosingTagStart(selectBody, "option", openTag.endIndex, nextStart)
            val contentEnd = if (closeIdx in openTag.endIndex..nextStart) closeIdx else nextStart
            val label = cleanText(selectBody.substring(openTag.endIndex, contentEnd))
            val value = attrsValueOrLabel(openTag.attrs["value"], label)
            UConfigSelectOption(
                value = value,
                label = label,
                selected = openTag.attrs.containsKey("selected"),
                disabled = parentDisabled || openTag.attrs.containsKey("disabled"),
            )
        }
    }

    /**
     * 扫描指定标签名的全部开标签；严格追踪单/双引号并跳过 HTML 注释，避免属性值内合法 `>` 截断标签。
     */
    internal fun scanOpeningTags(html: String, tagName: String): List<HtmlOpeningTag> =
        scanOpeningTagsStrict(html, tagName) ?: emptyList()

    /**
     * 严格版开标签扫描器：若目标标签存在未闭合引号或未闭合 `>`，返回 `null` 触发上层兜底。
     */
    internal fun scanOpeningTagsStrict(html: String, tagName: String): List<HtmlOpeningTag>? {
        val result = mutableListOf<HtmlOpeningTag>()
        val len = html.length
        val targetLen = tagName.length
        var i = 0
        while (i < len) {
            val lt = html.indexOf('<', i)
            if (lt < 0) break
            // 跳过 HTML 注释
            if (html.startsWith("<!--", lt)) {
                val commentEnd = html.indexOf("-->", lt + 4)
                i = if (commentEnd >= 0) commentEnd + 3 else len
                continue
            }
            val nameStart = lt + 1
            if (nameStart + targetLen <= len &&
                html.regionMatches(nameStart, tagName, 0, targetLen, ignoreCase = true)
            ) {
                val afterName = nameStart + targetLen
                val boundaryOk = afterName == len ||
                    html[afterName].isWhitespace() ||
                    html[afterName] == '>' ||
                    html[afterName] == '/'
                if (boundaryOk) {
                    val tagEnd = findTagCloseIndex(html, afterName) ?: return null
                    var attrEnd = tagEnd
                    var selfClosing = false
                    var trimIdx = attrEnd - 1
                    while (trimIdx >= afterName && html[trimIdx].isWhitespace()) trimIdx--
                    if (trimIdx >= afterName && html[trimIdx] == '/') {
                        selfClosing = true
                        attrEnd = trimIdx
                    }
                    val rawAttrs = html.substring(afterName, attrEnd)
                    result += HtmlOpeningTag(
                        startIndex = lt,
                        endIndex = tagEnd + 1,
                        attrs = parseAttributes(rawAttrs),
                        selfClosing = selfClosing,
                    )
                    i = tagEnd + 1
                    continue
                }
            }
            i = lt + 1
        }
        return result
    }

    internal fun scanPairedElements(html: String, tagName: String): List<HtmlElement> =
        scanPairedElementsStrict(html, tagName) ?: emptyList()

    internal fun scanPairedElementsStrict(html: String, tagName: String): List<HtmlElement>? {
        val openTags = scanOpeningTagsStrict(html, tagName) ?: return null
        val result = mutableListOf<HtmlElement>()
        var cursor = 0
        for (openTag in openTags) {
            if (openTag.startIndex < cursor) continue
            if (openTag.selfClosing) {
                result += HtmlElement(openTag = openTag, innerHtml = "", closeEndIndex = openTag.endIndex)
                cursor = openTag.endIndex
                continue
            }
            val closeRange = findClosingTagRange(html, tagName, openTag.endIndex) ?: return null
            result += HtmlElement(
                openTag = openTag,
                innerHtml = html.substring(openTag.endIndex, closeRange.first),
                closeEndIndex = closeRange.last + 1,
            )
            cursor = closeRange.last + 1
        }
        return result
    }

    private fun findDisabledFieldsetRanges(html: String): List<IntRange> {
        val fieldsets = scanPairedElements(html, "fieldset")
        if (fieldsets.isEmpty()) return emptyList()
        return fieldsets.mapNotNull { fs ->
            if (!fs.openTag.attrs.containsKey("disabled")) return@mapNotNull null
            val firstLegend = scanPairedElements(fs.innerHtml, "legend").firstOrNull()
            val bodyStart = fs.openTag.endIndex + (firstLegend?.closeEndIndex ?: 0)
            if (bodyStart < fs.closeEndIndex) bodyStart..fs.closeEndIndex else null
        }
    }

    private fun isInsideDisabledFieldset(index: Int, ranges: List<IntRange>): Boolean =
        ranges.any { index in it }

    private fun findTagCloseIndex(html: String, fromIndex: Int): Int? {
        var i = fromIndex
        var quote: Char? = null
        while (i < html.length) {
            val ch = html[i]
            if (quote != null) {
                if (ch == quote) quote = null
            } else {
                when (ch) {
                    '"', '\'' -> quote = ch
                    '>' -> return i
                }
            }
            i++
        }
        return null
    }

    private fun findClosingTagStart(html: String, tagName: String, fromIndex: Int, endExclusive: Int): Int {
        val range = findClosingTagRange(html, tagName, fromIndex, endExclusive) ?: return -1
        return range.first
    }

    private fun findClosingTagRange(
        html: String,
        tagName: String,
        fromIndex: Int,
        endExclusive: Int = html.length,
    ): IntRange? {
        val limit = endExclusive.coerceAtMost(html.length)
        val targetLen = tagName.length
        var i = fromIndex
        while (i < limit) {
            val lt = html.indexOf('<', i)
            if (lt < 0 || lt >= limit) return null
            if (html.startsWith("<!--", lt)) {
                val commentEnd = html.indexOf("-->", lt + 4)
                i = if (commentEnd >= 0) commentEnd + 3 else limit
                continue
            }
            if (lt + 2 + targetLen <= limit && html[lt + 1] == '/' &&
                html.regionMatches(lt + 2, tagName, 0, targetLen, ignoreCase = true)
            ) {
                var pos = lt + 2 + targetLen
                while (pos < limit && html[pos].isWhitespace()) pos++
                if (pos < limit && html[pos] == '>') {
                    return lt..pos
                }
            }
            i = lt + 1
        }
        return null
    }

    /**
     * 引号感知的 HTML 属性解析器：支持双引号、单引号、无引号值及布尔属性，重复属性按 HTML 规范保留首次出现值。
     */
    internal fun parseAttributes(rawAttrs: String): Map<String, String> = buildMap {
        val len = rawAttrs.length
        var i = 0
        while (i < len) {
            while (i < len && (rawAttrs[i].isWhitespace() || rawAttrs[i] == '/')) i++
            if (i >= len) break

            val nameStart = i
            while (i < len && !rawAttrs[i].isWhitespace() && rawAttrs[i] != '=' && rawAttrs[i] != '/' && rawAttrs[i] != '>') {
                i++
            }
            val name = rawAttrs.substring(nameStart, i).lowercase()
            if (name.isEmpty()) {
                i++
                continue
            }

            while (i < len && rawAttrs[i].isWhitespace()) i++
            val value = if (i < len && rawAttrs[i] == '=') {
                i++
                while (i < len && rawAttrs[i].isWhitespace()) i++
                if (i >= len) {
                    ""
                } else if (rawAttrs[i] == '"' || rawAttrs[i] == '\'') {
                    val quote = rawAttrs[i]
                    i++
                    val valStart = i
                    while (i < len && rawAttrs[i] != quote) i++
                    val extracted = rawAttrs.substring(valStart, i)
                    if (i < len && rawAttrs[i] == quote) i++
                    extracted
                } else {
                    val valStart = i
                    while (i < len && !rawAttrs[i].isWhitespace() && rawAttrs[i] != '>') i++
                    rawAttrs.substring(valStart, i)
                }
            } else {
                ""
            }
            if (!containsKey(name)) {
                put(name, value)
            }
        }
    }

    private fun attrsValueOrLabel(rawValue: String?, label: String): String =
        rawValue?.let(::unescapeHtml) ?: label

    internal fun unescapeHtml(raw: String): String {
        val decodedNumeric = NumericEntityRegex.replace(raw) { match ->
            val codePoint = match.groups[1]?.value?.toIntOrNull(16)
                ?: match.groups[2]?.value?.toIntOrNull(10)
            if (codePoint != null && Character.isValidCodePoint(codePoint)) {
                String(Character.toChars(codePoint))
            } else {
                match.value
            }
        }
        return decodedNumeric.unescapeXml()
    }

    private fun cleanText(rawHtml: String): String = unescapeHtml(HtmlTagRegex.replace(rawHtml, ""))
        .replace(WhitespaceRegex, " ")
        .trim()

    /**
     * 将原站 `xl_<num>` 语言排除字段解码为可读标签（如 `Japanese (Translated)`），兜底未带 `<label>` 的 DOM 结构。
     */
    internal fun describeExcludedLanguage(fieldName: String): String? {
        val code = fieldName.removePrefix("xl_").toIntOrNull() ?: return null
        val variant = when {
            code >= 2048 -> "Rewrite"
            code >= 1024 -> "Translated"
            else -> "Original"
        }
        val base = code % 1024
        val language = ExcludedLanguageBaseNames[base] ?: return null
        return "$language · $variant"
    }

    private val NonDataInputTypes = setOf("submit", "button", "image", "reset", "file")

    private val ExcludedLanguageBaseNames = mapOf(
        0 to "Japanese",
        1 to "English",
        10 to "Chinese",
        20 to "Dutch",
        30 to "French",
        40 to "German",
        50 to "Hungarian",
        60 to "Italian",
        70 to "Korean",
        80 to "Polish",
        90 to "Portuguese",
        100 to "Russian",
        110 to "Spanish",
        120 to "Thai",
        130 to "Vietnamese",
        254 to "N/A",
        255 to "Other",
    )
}
