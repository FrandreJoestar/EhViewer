package com.hippo.ehviewer.client.data

import com.hippo.ehviewer.client.EhUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FavListUrlBuilderTest {
    @Test
    fun buildFavSearchKeywordHandlesNoteOnlyToggle() {
        assertEquals("", buildFavSearchKeyword("   ", searchNoteOnly = true))
        assertEquals("my note", buildFavSearchKeyword("  my note  ", searchNoteOnly = false))
        assertEquals("favnote:todo", buildFavSearchKeyword("todo", searchNoteOnly = true))
        assertEquals("favnote:\"read later\"", buildFavSearchKeyword("read later", searchNoteOnly = true))
        assertEquals("favnote:\"read later\"", buildFavSearchKeyword("\"read later\"", searchNoteOnly = true))
        assertEquals("favnote:existing", buildFavSearchKeyword("favnote:existing", searchNoteOnly = true))
        assertEquals("tag1 FAVNOTE:keep", buildFavSearchKeyword("tag1 FAVNOTE:keep", searchNoteOnly = true))
    }

    @Test
    fun buildIncludesInlineSetAndClearsOnPagination() {
        val builder = FavListUrlBuilder(
            favCat = 2,
            keyword = "favnote:good",
            sortOrder = FavListUrlBuilder.FAV_SORT_GALLERY_UPDATE,
        )

        val firstUrl = builder.build(host = EhUrl.DOMAIN_E)
        assertTrue(firstUrl.contains("favcat=2"))
        assertTrue(firstUrl.contains("f_search=favnote%3Agood"))
        assertTrue(firstUrl.contains("inline_set=fs_p"))

        builder.setIndex("12345-67890", isNext = true)
        val nextUrl = builder.build(host = EhUrl.DOMAIN_E)
        assertTrue(nextUrl.contains("next=12345-67890"))
        assertFalse(nextUrl.contains("inline_set="))
    }
}
