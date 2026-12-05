package com.hippo.ehviewer.client.parser

/**
 * 原站官方公告条目（来自 `news.php`）。
 */
data class SiteNewsItem(
    val title: String,
    val date: String,
    val body: String,
)

/**
 * 原站 Hath Perks 特权项（来自 `hathperks.php`）。
 */
data class HathPerkItem(
    val name: String,
    val description: String,
    val costText: String,
    val unlocked: Boolean,
)

/**
 * `hathperks.php` 整页解析结果。
 */
data class HathPerksResult(
    val hathBalance: String?,
    val perks: List<HathPerkItem>,
)

/**
 * GP 交易所买卖盘口条目（来自 `exchange.php?t=gp`）。
 */
data class ExchangeOrderRow(
    val volume: String,
    val unitPrice: String,
)

/**
 * `exchange.php?t=gp` 整页行情解析结果。
 */
data class GpExchangeResult(
    val availableCredits: Int?,
    val availableKgp: Int?,
    val avgPriceText: String?,
    val asks: List<ExchangeOrderRow>,
    val bids: List<ExchangeOrderRow>,
)

object SiteHubParser {
    private val NewsBlockRegex = Regex(
        """<div\b[^>]*class\s*=\s*["'][^"']*nhead[^"']*["'][^>]*>([\s\S]*?)</div>\s*<div\b[^>]*class\s*=\s*["'][^"']*ntext[^"']*["'][^>]*>([\s\S]*?)</div>""",
        RegexOption.IGNORE_CASE,
    )
    private val NewsHeadingFallbackRegex = Regex(
        """<h[23][^>]*>([\s\S]*?)</h[23]>\s*(?:<p[^>]*>([\s\S]*?)</p>|<div[^>]*>([\s\S]*?)</div>)""",
        RegexOption.IGNORE_CASE,
    )
    private val NewsDateRegex = Regex("""(\d{1,2}\s+[A-Za-z]+\s+\d{4}|\d{4}-\d{2}-\d{2})""")
    private val RowRegex = Regex("""<tr\b[^>]*>([\s\S]*?)</tr>""", RegexOption.IGNORE_CASE)
    private val CellRegex = Regex("""<td\b[^>]*>([\s\S]*?)</td>""", RegexOption.IGNORE_CASE)
    private val HathBalanceRegex = Regex("""(?:Available|You currently have)\s*:?\s*([\d,]+)\s*Hath""", RegexOption.IGNORE_CASE)
    private val FundsCreditsRegex = Regex("""Available:\s*([\d,]+)\s*Credits""", RegexOption.IGNORE_CASE)
    private val FundsGpRegex = Regex("""Available:\s*([\d,]+)\s*kGP""", RegexOption.IGNORE_CASE)
    private val AvgPriceRegex = Regex("""(?:Avg|Last|Recent)[^<\n]{0,40}?([\d,]+)\s*(?:C|Credits)(?:/kGP)?""", RegexOption.IGNORE_CASE)
    private val OrderTableRegex = Regex("""<table\b[^>]*>([\s\S]*?)</table>""", RegexOption.IGNORE_CASE)
    private val NumberRegex = Regex("""^[\d,]+(?:\.\d+)?(?:\s*(?:kGP|GP|C|Credits))?$""", RegexOption.IGNORE_CASE)
    private val BrRegex = Regex("""<br\s*/?>|</p>""", RegexOption.IGNORE_CASE)
    private val HtmlTagRegex = Regex("""<[^>]+>""")
    private val MultiBlankLinesRegex = Regex("""\n{3,}""")
    private val InlineSpacesRegex = Regex("""[ \t]+""")

    /**
     * 解析 `news.php` 官方公告列表。
     */
    fun parseNews(html: String): List<SiteNewsItem> {
        val items = mutableListOf<SiteNewsItem>()
        NewsBlockRegex.findAll(html).forEach { match ->
            val headText = cleanSingleLine(match.groupValues[1])
            val bodyText = cleanMultiline(match.groupValues[2])
            if (headText.isEmpty() && bodyText.isEmpty()) return@forEach
            val date = NewsDateRegex.find(headText)?.groupValues?.get(1).orEmpty()
            val title = if (date.isNotEmpty()) {
                headText.replace(date, "").trim(' ', '-', ':', '·')
            } else {
                headText
            }.ifEmpty { headText }
            items += SiteNewsItem(title = title, date = date, body = bodyText)
        }
        if (items.isNotEmpty()) return items

        NewsHeadingFallbackRegex.findAll(html).forEach { match ->
            val title = cleanSingleLine(match.groupValues[1])
            val rawBody = match.groupValues[2].ifEmpty { match.groupValues[3] }
            val body = cleanMultiline(rawBody)
            if (title.isNotEmpty() && body.isNotEmpty()) {
                val date = NewsDateRegex.find(title)?.groupValues?.get(1).orEmpty()
                items += SiteNewsItem(title = title, date = date, body = body)
            }
        }
        return items
    }

    /**
     * 解析 `hathperks.php` Hath 余额与全部特权解锁状态。
     */
    fun parseHathPerks(html: String): HathPerksResult {
        val balance = HathBalanceRegex.find(html)?.groupValues?.get(1)?.let { "$it Hath" }
        val perks = mutableListOf<HathPerkItem>()
        RowRegex.findAll(html).forEach { rowMatch ->
            val cells = CellRegex.findAll(rowMatch.groupValues[1]).map { it.groupValues[1] }.toList()
            if (cells.size < 3) return@forEach
            val name = cleanSingleLine(cells[0])
            val desc = cleanSingleLine(cells[1])
            val actionHtml = cells.drop(2).joinToString(" ")
            val actionText = cleanSingleLine(actionHtml)
            if (name.isEmpty() || desc.isEmpty()) return@forEach
            if (name.equals("Perk", ignoreCase = true) || name.equals("Name", ignoreCase = true)) return@forEach
            val unlocked = actionText.contains("Obtained", ignoreCase = true) ||
                actionText.contains("Unlocked", ignoreCase = true) ||
                actionText.contains("Active", ignoreCase = true) ||
                actionHtml.contains("disabled", ignoreCase = true)
            perks += HathPerkItem(
                name = name,
                description = desc,
                costText = actionText,
                unlocked = unlocked,
            )
        }
        return HathPerksResult(hathBalance = balance, perks = perks)
    }

    /**
     * 解析 `exchange.php?t=gp` 资金余额、参考成交价与买卖盘口。
     */
    fun parseGpExchange(html: String): GpExchangeResult {
        val credits = FundsCreditsRegex.find(html)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull()
        val kgp = FundsGpRegex.find(html)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull()
        val avgPrice = AvgPriceRegex.find(html)?.groupValues?.get(1)?.let { "$it C / kGP" }

        val asks = mutableListOf<ExchangeOrderRow>()
        val bids = mutableListOf<ExchangeOrderRow>()
        val orderTables = mutableListOf<List<ExchangeOrderRow>>()

        OrderTableRegex.findAll(html).forEach { tableMatch ->
            val rows = mutableListOf<ExchangeOrderRow>()
            RowRegex.findAll(tableMatch.groupValues[1]).forEach { rowMatch ->
                val cells = CellRegex.findAll(rowMatch.groupValues[1]).map { cleanSingleLine(it.groupValues[1]) }.toList()
                if (cells.size >= 2 && NumberRegex.matches(cells[0]) && NumberRegex.matches(cells[1])) {
                    rows += ExchangeOrderRow(volume = cells[0], unitPrice = cells[1])
                }
            }
            if (rows.isNotEmpty()) {
                orderTables += rows
            }
        }
        if (orderTables.isNotEmpty()) asks += orderTables[0].take(10)
        if (orderTables.size >= 2) bids += orderTables[1].take(10)

        return GpExchangeResult(
            availableCredits = credits,
            availableKgp = kgp,
            avgPriceText = avgPrice,
            asks = asks,
            bids = bids,
        )
    }

    private fun cleanSingleLine(raw: String): String = UConfigFormParser.unescapeHtml(HtmlTagRegex.replace(raw, ""))
        .replace(Regex("""\s+"""), " ")
        .trim()

    private fun cleanMultiline(raw: String): String {
        val withBreaks = BrRegex.replace(raw, "\n")
        val stripped = UConfigFormParser.unescapeHtml(HtmlTagRegex.replace(withBreaks, ""))
        return stripped.lines()
            .joinToString("\n") { it.replace(InlineSpacesRegex, " ").trim() }
            .replace(MultiBlankLinesRegex, "\n\n")
            .trim()
    }
}
