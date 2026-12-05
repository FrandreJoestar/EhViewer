package com.hippo.ehviewer.client.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteHubParserTest {
    @Test
    fun parseNewsExtractsDateTitleAndParagraphs() {
        val html = """
            <div class="nhead">2026-04-12 - Server Maintenance Update</div>
            <div class="ntext">Line one.<br/>Line two &amp; done.</div>
        """.trimIndent()

        val list = SiteHubParser.parseNews(html)
        assertEquals(1, list.size)
        assertEquals("2026-04-12", list[0].date)
        assertEquals("Server Maintenance Update", list[0].title)
        assertEquals("Line one.\nLine two & done.", list[0].body)
    }

    @Test
    fun parseHathPerksExtractsBalanceAndUnlockStatus() {
        val html = """
            <p>Available: 1,250 Hath</p>
            <table>
              <tr><td>Perk</td><td>Description</td><td>Cost</td></tr>
              <tr><td>Source Nexus</td><td>View original images</td><td><input type="submit" value="Obtained" disabled="disabled" /></td></tr>
              <tr><td>Multi-Page Viewer</td><td>Read all pages continuously</td><td>300 Hath</td></tr>
            </table>
        """.trimIndent()

        val result = SiteHubParser.parseHathPerks(html)
        assertEquals("1,250 Hath", result.hathBalance)
        assertEquals(2, result.perks.size)
        assertEquals("Source Nexus", result.perks[0].name)
        assertTrue(result.perks[0].unlocked)
        assertEquals("Multi-Page Viewer", result.perks[1].name)
        assertFalse(result.perks[1].unlocked)
        assertEquals("300 Hath", result.perks[1].costText)
    }

    @Test
    fun parseGpExchangeExtractsBalancesPriceAndOrderBooks() {
        val html = """
            <div>Available: 45,000 Credits | Available: 120 kGP</div>
            <div>Avg: 128 C/kGP</div>
            <table>
              <tr><td>100 kGP</td><td>129 C</td></tr>
              <tr><td>250 kGP</td><td>130 C</td></tr>
            </table>
            <table>
              <tr><td>80 kGP</td><td>127 C</td></tr>
            </table>
        """.trimIndent()

        val result = SiteHubParser.parseGpExchange(html)
        assertEquals(45000, result.availableCredits)
        assertEquals(120, result.availableKgp)
        assertEquals("128 C / kGP", result.avgPriceText)
        assertEquals(2, result.asks.size)
        assertEquals("100 kGP", result.asks[0].volume)
        assertEquals(1, result.bids.size)
        assertEquals("127 C", result.bids[0].unitPrice)
    }
}
