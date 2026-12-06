package com.hippo.ehviewer.ui.main

import com.hippo.ehviewer.client.EhUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchFilterCategoryTest {
    @Test
    fun isAllSearchCategoriesSelected_handlesAllPartialZeroAndNone() {
        assertTrue(isAllSearchCategoriesSelected(EhUtils.ALL_CATEGORY))
        assertFalse(isAllSearchCategoriesSelected(0))
        assertFalse(isAllSearchCategoriesSelected(EhUtils.NONE))
        assertFalse(isAllSearchCategoriesSelected(EhUtils.DOUJINSHI or EhUtils.MANGA))
    }

    @Test
    fun toggleAllSearchCategories_clearsWhenAllSelectedAndSelectsAllOtherwise() {
        assertEquals(0, toggleAllSearchCategories(EhUtils.ALL_CATEGORY))
        assertEquals(EhUtils.ALL_CATEGORY, toggleAllSearchCategories(0))
        assertEquals(EhUtils.ALL_CATEGORY, toggleAllSearchCategories(EhUtils.NONE))
        assertEquals(EhUtils.ALL_CATEGORY, toggleAllSearchCategories(EhUtils.DOUJINSHI))
    }

    @Test
    fun toggleSearchCategory_handlesNoneWithoutBitCorruption() {
        assertEquals(EhUtils.DOUJINSHI, toggleSearchCategory(EhUtils.NONE, EhUtils.DOUJINSHI))
        assertEquals(EhUtils.DOUJINSHI, toggleSearchCategory(0, EhUtils.DOUJINSHI))
        assertEquals(0, toggleSearchCategory(EhUtils.DOUJINSHI, EhUtils.DOUJINSHI))
        assertEquals(
            EhUtils.ALL_CATEGORY xor EhUtils.MANGA,
            toggleSearchCategory(EhUtils.ALL_CATEGORY, EhUtils.MANGA),
        )
    }
}
