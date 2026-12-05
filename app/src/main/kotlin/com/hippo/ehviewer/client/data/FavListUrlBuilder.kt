/*
 * Copyright 2016 Hippo Seven
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.hippo.ehviewer.client.data

import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.addQueryParameter
import com.hippo.ehviewer.client.addQueryParameterIfNotBlank
import com.hippo.ehviewer.client.ehUrl
import kotlinx.serialization.Serializable

@Serializable
data class FavListUrlBuilder(
    val favCat: Int = FAV_CAT_ALL,
    val keyword: String? = null,
    private var jumpTo: String? = null,
    private var prev: String? = null,
    private var next: String? = null,
    private var sortOrder: String? = null,
) {
    val isLocal
        get() = favCat == FAV_CAT_LOCAL

    fun setIndex(index: String?, isNext: Boolean) {
        next = index.takeIf { isNext }
        prev = index.takeUnless { isNext }
        jumpTo = null
        // 翻页请求不再重复发送 inline_set，避免服务端重复切换偏好
        sortOrder = null
    }

    fun build(host: String = EhUrl.domain) = ehUrl(EhUrl.FAV_PATH, host = host) {
        when {
            isValidFavCat(favCat) -> addQueryParameter("favcat", "$favCat")
            favCat == FAV_CAT_ALL -> addQueryParameter("favcat", "all")
        }
        addQueryParameterIfNotBlank("f_search", keyword)
        addQueryParameterIfNotBlank("prev", prev)
        addQueryParameterIfNotBlank("next", next)
        addQueryParameterIfNotBlank("seek", jumpTo)
        addQueryParameterIfNotBlank("inline_set", sortOrder)
    }.buildString()

    companion object {
        const val FAV_CAT_ALL = -1
        const val FAV_CAT_LOCAL = -2
        const val FAV_SORT_FAVORITED_TIME = "fs_f"
        const val FAV_SORT_GALLERY_UPDATE = "fs_p"
        fun isValidFavCat(favCat: Int) = favCat in 0..9
    }
}

private val FavNotePrefixRegex = Regex("(?i)(?:^|\\s)favnote:")

/**
 * 组装云端收藏搜索关键词；开启「仅搜收藏备注」时自动补全原站 `favnote:` 前缀，
 * 若用户已手动输入 `favnote:` 则保持原样不重复拼接。
 */
internal fun buildFavSearchKeyword(rawQuery: String, searchNoteOnly: Boolean): String {
    val trimmed = rawQuery.trim()
    if (trimmed.isEmpty() || !searchNoteOnly) return trimmed
    if (FavNotePrefixRegex.containsMatchIn(trimmed)) return trimmed
    return if (trimmed.any(Char::isWhitespace) && !(trimmed.startsWith('"') && trimmed.endsWith('"'))) {
        "favnote:\"$trimmed\""
    } else {
        "favnote:$trimmed"
    }
}
