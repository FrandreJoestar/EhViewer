package com.hippo.ehviewer.ui.experimental

import com.ehviewer.core.model.BaseGalleryInfo
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.client.data.ListUrlBuilder.Companion.MODE_NORMAL
import com.hippo.ehviewer.ui.main.AdvanceTable
import com.hippo.ehviewer.ui.screen.excludePinnedGallery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExperimentalUiHelpersTest {

    @Test
    fun `ExperimentalSearchFilterState defaults to all categories checked and ANY language`() {
        val initial = ExperimentalSearchFilterState()
        assertTrue(initial.isAllCategoriesSelected)
        assertTrue(initial.isCategoryChecked(EhUtils.DOUJINSHI))
        assertTrue(initial.isCategoryChecked(EhUtils.MANGA))
        assertTrue(initial.isCategoryChecked(EhUtils.NON_H))
        assertEquals(LANGUAGE_FILTER_ANY, initial.languageIndex)
        assertNotEquals(LANGUAGE_FILTER_ANY, LANGUAGE_FILTER_JAPANESE_RAW)
        assertEquals(0, initial.activeCount())
        assertEquals(0, initial.toAdvanceSearchMask())

        // 默认全选下不限定 f_cats（传递 EhUtils.NONE）
        val defaultBuilder = initial.buildListUrlBuilder(" ")
        assertEquals(EhUtils.NONE, defaultBuilder.category)
        assertNull(defaultBuilder.keyword)
    }

    @Test
    fun `ExperimentalSearchFilterState toggles exclusion and builds advance mask accurately`() {
        val initial = ExperimentalSearchFilterState()
        // 从默认全选取消「同人志」，等价于只排除了同人志
        val excludedDoujinshi = initial.toggleCategory(EhUtils.DOUJINSHI)
        assertFalse(excludedDoujinshi.isAllCategoriesSelected)
        assertFalse(excludedDoujinshi.isCategoryChecked(EhUtils.DOUJINSHI))
        assertTrue(excludedDoujinshi.isCategoryChecked(EhUtils.MANGA))
        assertEquals(1, excludedDoujinshi.activeCount())

        // 清空后只选「同人志 + 漫画」并配置其他条件
        val configured = initial
            .clearCategories()
            .toggleCategory(EhUtils.DOUJINSHI)
            .toggleCategory(EhUtils.MANGA)
            .copy(
                languageIndex = 1,
                minRating = 4,
                fromPage = 20,
                toPage = 60,
                onlyAnimated = true,
                onlyTorrents = true,
                disableLangFilter = true,
            )

        assertTrue(configured.isCategoryChecked(EhUtils.DOUJINSHI))
        assertTrue(configured.isCategoryChecked(EhUtils.MANGA))
        assertEquals(EhUtils.DOUJINSHI or EhUtils.MANGA, configured.categoryMask)
        assertEquals(AdvanceTable.STO or AdvanceTable.SFL, configured.toAdvanceSearchMask())
        assertEquals(7, configured.activeCount())

        val builder = configured.buildListUrlBuilder("blue archive")
        assertEquals(MODE_NORMAL, builder.mode)
        assertEquals(EhUtils.DOUJINSHI or EhUtils.MANGA, builder.category)
        assertEquals(1, builder.language)
        assertEquals(4, builder.minRating)
        assertEquals(20, builder.pageFrom)
        assertEquals(60, builder.pageTo)
        assertEquals(AdvanceTable.STO or AdvanceTable.SFL, builder.advanceSearch)
        assertEquals("blue archive other:animated$", builder.keyword)

        val restoredAll = configured.selectAllCategories()
        assertTrue(restoredAll.isAllCategoriesSelected)
    }

    @Test
    fun `ExperimentalSearchFilterState distinguishes Japanese raw from Any and preserves non-null keyword for language`() {
        val japaneseOnly = ExperimentalSearchFilterState(languageIndex = LANGUAGE_FILTER_JAPANESE_RAW)
        assertEquals(1, japaneseOnly.activeCount())
        val jaBuilder = japaneseOnly.buildListUrlBuilder("")
        assertEquals(-1, jaBuilder.language)
        assertEquals("-language:translated", jaBuilder.keyword)

        val chineseIdx = findLanguageFilterIndex("chinese").coerceAtLeast(0)
        val chineseOnly = ExperimentalSearchFilterState(languageIndex = chineseIdx)
        val zhBuilder = chineseOnly.buildListUrlBuilder("")
        assertEquals(chineseIdx, zhBuilder.language)
        assertEquals("", zhBuilder.keyword)
    }

    @Test
    fun `shouldShowExperimentalBottomBar returns true only when enabled and on top-level route`() {
        assertFalse(shouldShowExperimentalBottomBar(enabled = false, currentRoute = "home_page_screen"))
        assertTrue(shouldShowExperimentalBottomBar(enabled = true, currentRoute = "home_page_screen"))
        assertTrue(shouldShowExperimentalBottomBar(enabled = true, currentRoute = "experimental_search_screen"))
        assertTrue(shouldShowExperimentalBottomBar(enabled = true, currentRoute = "downloads_screen"))
        assertFalse(shouldShowExperimentalBottomBar(enabled = true, currentRoute = "gallery_detail_screen/123"))
        assertFalse(shouldShowExperimentalBottomBar(enabled = true, currentRoute = "reader_screen"))
        assertFalse(shouldShowExperimentalBottomBar(enabled = true, currentRoute = null))
    }

    @Test
    fun `excludePinnedGallery removes matching gid while preserving order when pinnedGid is null`() {
        val g1 = BaseGalleryInfo(gid = 10L, token = "a")
        val g2 = BaseGalleryInfo(gid = 20L, token = "b")
        val g3 = BaseGalleryInfo(gid = 30L, token = "c")
        val source = listOf(g1, g2, g3)

        assertEquals(listOf(10L, 20L, 30L), excludePinnedGallery(source, null).map { it.gid })
        assertEquals(listOf(10L, 30L), excludePinnedGallery(source, 20L).map { it.gid })
    }

    @Test
    fun `Japanese raw and animated filters use word boundaries instead of substring matches`() {
        // girl: / original: / full: 等含 "l:" 子串不应误跳过 -language:translated
        val girlTag = ExperimentalSearchFilterState(languageIndex = LANGUAGE_FILTER_JAPANESE_RAW)
            .buildListUrlBuilder("female:catgirl girl:blue original:yes full:color")
        assertEquals(
            "female:catgirl girl:blue original:yes full:color -language:translated",
            girlTag.keyword,
        )

        // 显式语言前缀（含大写 L:）应识别并跳过重复追加
        val explicitShortLang = ExperimentalSearchFilterState(languageIndex = LANGUAGE_FILTER_JAPANESE_RAW)
            .buildListUrlBuilder("L:english")
        assertEquals("L:english", explicitShortLang.keyword)

        // 标题关键词包含 animated 但未指定 other:animated 时，onlyAnimated 仍应追加标签
        val animatedTitle = ExperimentalSearchFilterState(onlyAnimated = true)
            .buildListUrlBuilder("animated wallpaper")
        assertEquals("animated wallpaper other:animated$", animatedTitle.keyword)

        // 已包含 other:animated 不重复追加
        val animatedTagged = ExperimentalSearchFilterState(onlyAnimated = true)
            .buildListUrlBuilder("female:catgirl other:animated$")
        assertEquals("female:catgirl other:animated$", animatedTagged.keyword)

        // Non-H 模式下 activeCount 忽略被锁定的分类掩码变化
        val masked = ExperimentalSearchFilterState(categoryMask = 1)
        assertEquals(1, masked.activeCount(ignoreCategory = false))
        assertEquals(0, masked.activeCount(ignoreCategory = true))
    }
}
