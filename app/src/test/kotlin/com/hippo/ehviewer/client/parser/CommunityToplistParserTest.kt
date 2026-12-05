package com.hippo.ehviewer.client.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunityToplistParserTest {
    @Test
    fun buildCommunityToplistCodeCombinesCategoryAndPeriod() {
        assertEquals("25", buildCommunityToplistCode(CommunityToplistCategory.UPLOADER, ToplistPeriod.YESTERDAY))
        assertEquals("21", buildCommunityToplistCode(CommunityToplistCategory.UPLOADER, ToplistPeriod.ALL_TIME))
        assertEquals("33", buildCommunityToplistCode(CommunityToplistCategory.TAGGING, ToplistPeriod.MONTH))
        assertEquals("42", buildCommunityToplistCode(CommunityToplistCategory.HATH, ToplistPeriod.YEAR))
    }

    @Test
    fun parseHandlesRankScoreNameLayoutAndPagination() {
        val html = """
            <table class="itg">
              <tr><th>Rank</th><th>Score</th><th>Uploader</th></tr>
              <tr><td>#1</td><td>98,420</td><td><a href="https://e-hentai.org/uploader/Alice+Bob">Alice Bob</a></td></tr>
              <tr><td>#2</td><td>51,200</td><td><a href="https://e-hentai.org/uploader/Carol">Carol</a></td></tr>
            </table>
            <a href="https://e-hentai.org/toplist.php?tl=25&amp;p=1">Next</a>
        """.trimIndent()

        val result = CommunityToplistParser.parse(html, currentPage = 0)
        assertTrue(result.hasNextPage)
        assertEquals(2, result.entries.size)
        assertEquals(1, result.entries[0].rank)
        assertEquals("Alice Bob", result.entries[0].name)
        assertEquals("98,420", result.entries[0].score)
        assertEquals("Alice Bob", result.entries[0].uploaderQuery)
        assertEquals(2, result.entries[1].rank)
        assertEquals("Carol", result.entries[1].name)

        val lastPage = CommunityToplistParser.parse(html, currentPage = 1)
        assertFalse(lastPage.hasNextPage)
    }
}
