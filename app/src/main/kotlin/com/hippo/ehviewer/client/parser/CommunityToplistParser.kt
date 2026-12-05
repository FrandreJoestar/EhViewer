package com.hippo.ehviewer.client.parser

import io.ktor.http.decodeURLQueryComponent

/**
 * 原站 `toplist.php` 社区贡献排行榜大类（与画廊榜 `11..15` 并列）。
 */
enum class CommunityToplistCategory(
    val prefix: String,
    val supportsUploaderNavigation: Boolean,
) {
    UPLOADER("2", true),
    TAGGING("3", false),
    HATH("4", false),
}

/**
 * 原站 `toplist.php` 通用时间维度后缀。
 */
enum class ToplistPeriod(val suffix: String) {
    YESTERDAY("5"),
    MONTH("3"),
    YEAR("2"),
    ALL_TIME("1"),
}

fun buildCommunityToplistCode(
    category: CommunityToplistCategory,
    period: ToplistPeriod,
): String = "${category.prefix}${period.suffix}"

/**
 * 社区排行榜单行条目。
 */
data class CommunityToplistEntry(
    val rank: Int,
    val name: String,
    val score: String,
    val uploaderQuery: String? = null,
)

/**
 * 社区排行榜整页解析结果。
 */
data class CommunityToplistResult(
    val entries: List<CommunityToplistEntry>,
    val hasNextPage: Boolean,
)

object CommunityToplistParser {
    private val RowRegex = Regex("""<tr\b[^>]*>([\s\S]*?)</tr>""", RegexOption.IGNORE_CASE)
    private val CellRegex = Regex("""<td\b[^>]*>([\s\S]*?)</td>""", RegexOption.IGNORE_CASE)
    private val AnchorRegex = Regex("""<a\b[^>]*href\s*=\s*["']([^"']+)["'][^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
    private val UploaderPathRegex = Regex("""/uploader/([^/?#]+)""", RegexOption.IGNORE_CASE)
    private val HtmlTagRegex = Regex("""<[^>]+>""")
    private val WhitespaceRegex = Regex("""\s+""")
    private val RankRegex = Regex("""^#?(\d+)$""")
    private val ScoreRegex = Regex("""^[\d,]+(?:\.\d+)?$""")

    /**
     * 解析 `toplist.php?tl=21..45` 社区排行榜表格，兼容 `排名/积分/名称` 与 `排名/名称/积分` 两种列序。
     */
    fun parse(html: String, currentPage: Int = 0): CommunityToplistResult {
        val entries = mutableListOf<CommunityToplistEntry>()
        RowRegex.findAll(html).forEach { rowMatch ->
            val cells = CellRegex.findAll(rowMatch.groupValues[1]).map { it.groupValues[1] }.toList()
            if (cells.size < 3) return@forEach

            val firstText = cleanText(cells[0])
            val rank = RankRegex.find(firstText)?.groupValues?.get(1)?.toIntOrNull() ?: return@forEach

            val secondText = cleanText(cells[1])
            val thirdText = cleanText(cells[2])

            val secondIsScore = ScoreRegex.matches(secondText) && !cells[1].contains("<a", ignoreCase = true)
            val nameCellHtml: String
            val scoreText: String
            if (secondIsScore && thirdText.isNotEmpty()) {
                scoreText = secondText
                nameCellHtml = cells[2]
            } else {
                nameCellHtml = cells[1]
                scoreText = thirdText
            }

            val anchor = AnchorRegex.find(nameCellHtml)
            val name = if (anchor != null) {
                cleanText(anchor.groupValues[2]).ifEmpty { cleanText(nameCellHtml) }
            } else {
                cleanText(nameCellHtml)
            }
            if (name.isEmpty()) return@forEach

            val uploaderQuery = anchor?.groupValues?.get(1)?.let { href ->
                UploaderPathRegex.find(href)?.groupValues?.get(1)?.let { encoded ->
                    runCatching { encoded.decodeURLQueryComponent(plusIsSpace = true) }.getOrDefault(name)
                }
            } ?: name

            entries += CommunityToplistEntry(
                rank = rank,
                name = name,
                score = scoreText,
                uploaderQuery = uploaderQuery,
            )
        }

        val nextPageMarker = "p=${currentPage + 1}"
        val hasNextPage = html.contains(nextPageMarker, ignoreCase = true)
        return CommunityToplistResult(
            entries = entries,
            hasNextPage = hasNextPage,
        )
    }

    private fun cleanText(raw: String): String = UConfigFormParser.unescapeHtml(HtmlTagRegex.replace(raw, ""))
        .replace(WhitespaceRegex, " ")
        .trim()
}
