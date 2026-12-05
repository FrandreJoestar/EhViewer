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

object UConfigFormParser {
    private val FormRegex = Regex("""<form\b[^>]*>([\s\S]*?)</form>""", RegexOption.IGNORE_CASE)
    private val LabelRegex = Regex("""<label\b[^>]*\bfor\s*=\s*["']([^"']+)["'][^>]*>([\s\S]*?)</label>""", RegexOption.IGNORE_CASE)
    private val InputRegex = Regex("""<input\b([^>]*?)/?>""", RegexOption.IGNORE_CASE)
    private val SelectRegex = Regex("""<select\b([^>]*)>([\s\S]*?)</select>""", RegexOption.IGNORE_CASE)
    private val OptionRegex = Regex("""<option\b([^>]*)>([\s\S]*?)</option>""", RegexOption.IGNORE_CASE)
    private val TextAreaRegex = Regex("""<textarea\b([^>]*)>([\s\S]*?)</textarea>""", RegexOption.IGNORE_CASE)
    private val AttrRegex = Regex("""([a-zA-Z_:][-a-zA-Z0-9_:.]*)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+)))?""")
    private val HtmlTagRegex = Regex("""<[^>]+>""")
    private val WhitespaceRegex = Regex("""\s+""")
    private val NumericEntityRegex = Regex("""&#(?:x([0-9a-fA-F]+)|(\d+));""")

    /**
     * 解析 `uconfig.php` 整页 HTML，提取主设置表单快照与当前激活 Profile 名称。
     * 若页面不包含主设置表单（例如未登录或响应异常），返回 `null`。
     */
    fun parse(html: String): UConfigSnapshot? {
        val forms = FormRegex.findAll(html).map { it.groupValues[1] }.toList()
        if (forms.isEmpty()) return null

        val profiles = extractProfiles(html)
        val selectedProfile = profiles.firstOrNull { it.selected } ?: profiles.firstOrNull()
        val profileName = selectedProfile?.label
        // 优先命中包含分辨率字段 xr 或提交按钮 apply 的主设置表单，避开顶部独立 Profile 管理表单
        val mainForm = forms.firstOrNull { body ->
            body.contains("name=\"xr\"", ignoreCase = true) ||
                body.contains("name='xr'", ignoreCase = true) ||
                body.contains("name=\"apply\"", ignoreCase = true) ||
                body.contains("name='apply'", ignoreCase = true)
        } ?: return null

        val labelByFor = buildMap {
            LabelRegex.findAll(mainForm).forEach { match ->
                val forId = match.groupValues[1].trim()
                val text = cleanText(match.groupValues[2])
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

        InputRegex.findAll(mainForm).forEach { match ->
            val attrs = parseAttributes(match.groupValues[1])
            val name = attrs["name"]?.trim().orEmpty()
            if (name.isEmpty()) return@forEach
            val type = attrs["type"]?.lowercase()?.trim().orEmpty().ifEmpty { "text" }
            if (type in NonDataInputTypes) return@forEach

            val value = unescapeHtml(attrs["value"].orEmpty())
            val id = attrs["id"]?.trim()?.takeIf { it.isNotEmpty() }
            val checked = attrs.containsKey("checked")
            val disabled = attrs.containsKey("disabled")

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
                    if (checked) {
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
                    if (checked) {
                        rawFields += name to effectiveValue
                    }
                }
                else -> {
                    rawFields += name to value
                }
            }
        }

        SelectRegex.findAll(mainForm).forEach { match ->
            val attrs = parseAttributes(match.groupValues[1])
            val name = attrs["name"]?.trim().orEmpty()
            if (name.isEmpty()) return@forEach
            val options = OptionRegex.findAll(match.groupValues[2]).map { optMatch ->
                val optAttrs = parseAttributes(optMatch.groupValues[1])
                val label = cleanText(optMatch.groupValues[2])
                val value = attrsValueOrLabel(optAttrs["value"], label)
                UConfigSelectOption(
                    value = value,
                    label = label,
                    selected = optAttrs.containsKey("selected"),
                )
            }.toList()
            if (options.isNotEmpty()) {
                selectFields[name] = options
                val selectedValue = options.firstOrNull { it.selected }?.value ?: options.first().value
                rawFields += name to selectedValue
            }
        }

        TextAreaRegex.findAll(mainForm).forEach { match ->
            val attrs = parseAttributes(match.groupValues[1])
            val name = attrs["name"]?.trim().orEmpty()
            if (name.isEmpty()) return@forEach
            val content = unescapeHtml(match.groupValues[2])
            textAreas[name] = content
            rawFields += name to content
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
     * 基于原始全量快照合并局部改动，生成安全的全量 POST 表单参数，保证未知字段原样回传不被清零。
     */
    fun buildPostParams(
        snapshot: UConfigSnapshot,
        overrides: UConfigOverrides,
    ): List<Pair<String, String>> {
        val result = mutableListOf<Pair<String, String>>()
        val overriddenSingleKeys = overrides.singleValues.keys
        val overriddenCheckboxKeys = overrides.checkboxValues.keys
        val emittedSingleKeys = hashSetOf<String>()

        snapshot.rawFields.forEach { (key, value) ->
            when {
                key == "apply" -> Unit
                key in overriddenSingleKeys -> {
                    if (emittedSingleKeys.add(key)) {
                        result += key to overrides.singleValues.getValue(key)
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

        overrides.singleValues.forEach { (key, value) ->
            if (emittedSingleKeys.add(key)) {
                result += key to value
            }
        }

        overrides.checkboxValues.forEach { (key, checked) ->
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
        SelectRegex.findAll(html).forEach { match ->
            val attrs = parseAttributes(match.groupValues[1])
            if (attrs["name"]?.equals("profile_set", ignoreCase = true) == true) {
                return OptionRegex.findAll(match.groupValues[2]).map { optMatch ->
                    val optAttrs = parseAttributes(optMatch.groupValues[1])
                    val label = cleanText(optMatch.groupValues[2])
                    val value = attrsValueOrLabel(optAttrs["value"], label)
                    UConfigSelectOption(
                        value = value,
                        label = label,
                        selected = optAttrs.containsKey("selected"),
                    )
                }.toList()
            }
        }
        return emptyList()
    }

    private fun parseAttributes(rawAttrs: String): Map<String, String> = buildMap {
        AttrRegex.findAll(rawAttrs).forEach { match ->
            val name = match.groupValues[1].lowercase()
            val value = when {
                match.groups[2] != null -> match.groupValues[2]
                match.groups[3] != null -> match.groupValues[3]
                match.groups[4] != null -> match.groupValues[4]
                else -> ""
            }
            put(name, value)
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
