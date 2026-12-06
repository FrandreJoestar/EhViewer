package com.hippo.ehviewer.spider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpiderInfoTest {
    @Test
    fun reconcileExpandsStalePagesFromGalleryAndLocalProgress() {
        val info = SpiderInfo(
            gid = 4203956L,
            token = "200508ac63",
            pages = 39,
            pTokenMap = hashMapOf(0 to "93baceece8", 339 to "699e42148b"),
        )

        val changed = reconcileSpiderInfoPages(
            spiderInfo = info,
            galleryPages = 1102,
            localMaxPage = 331,
        )

        assertTrue(changed)
        assertEquals(1102, info.pages)
    }

    @Test
    fun reconcileFallsBackToPTokenAndLocalPageWhenGalleryPagesMissing() {
        val info = SpiderInfo(
            gid = 4203956L,
            token = "200508ac63",
            pages = 39,
            pTokenMap = hashMapOf(0 to "93baceece8", 339 to "699e42148b"),
        )

        val changed = reconcileSpiderInfoPages(
            spiderInfo = info,
            galleryPages = 0,
            localMaxPage = 331,
        )

        assertTrue(changed)
        assertEquals(340, info.pages)
    }

    @Test
    fun reconcilePrefersLocalMaxPageWhenLargest() {
        val info = SpiderInfo(
            gid = 100L,
            token = "abcdef1234",
            pages = 10,
        )

        val changed = reconcileSpiderInfoPages(
            spiderInfo = info,
            galleryPages = 12,
            localMaxPage = 45,
        )

        assertTrue(changed)
        assertEquals(45, info.pages)
    }

    @Test
    fun reconcileReturnsFalseWhenAlreadyUpToDate() {
        val info = SpiderInfo(
            gid = 100L,
            token = "abcdef1234",
            pages = 1102,
            pTokenMap = hashMapOf(339 to "699e42148b"),
        )

        val changed = reconcileSpiderInfoPages(
            spiderInfo = info,
            galleryPages = 1102,
            localMaxPage = 331,
        )

        assertFalse(changed)
        assertEquals(1102, info.pages)
    }

    @Test
    fun shouldRequestOriginalImageSeparatesReadAndDownloadModes() {
        // 两者均关闭时仅单页强制查看原图触发
        assertFalse(shouldRequestOriginalImage(isDownloadMode = false, readOriginImage = false, downloadOriginImage = false, forceOriginal = false))
        assertFalse(shouldRequestOriginalImage(isDownloadMode = true, readOriginImage = false, downloadOriginImage = false, forceOriginal = false))
        assertTrue(shouldRequestOriginalImage(isDownloadMode = false, readOriginImage = false, downloadOriginImage = false, forceOriginal = true))

        // 仅开启后台下载原图时，在线观看仍走省流重采样，后台下载走原图
        assertFalse(shouldRequestOriginalImage(isDownloadMode = false, readOriginImage = false, downloadOriginImage = true, forceOriginal = false))
        assertTrue(shouldRequestOriginalImage(isDownloadMode = true, readOriginImage = false, downloadOriginImage = true, forceOriginal = false))

        // 仅开启在线观看原图时，后台下载仍走省流重采样，在线观看走原图
        assertTrue(shouldRequestOriginalImage(isDownloadMode = false, readOriginImage = true, downloadOriginImage = false, forceOriginal = false))
        assertFalse(shouldRequestOriginalImage(isDownloadMode = true, readOriginImage = true, downloadOriginImage = false, forceOriginal = false))
    }

    @Test
    fun shouldCleanUpAfterArchiveRequiresExplicitCommit() {
        // 即使磁盘上残留了非空 CBZ 残档，只要本次归档未明确提交成功就绝不清理散图
        assertFalse(
            shouldCleanUpAfterArchive(
                saveAsCbz = true,
                archiveCommitted = false,
                archiveExists = true,
                archiveSize = 4096L,
            ),
        )
        assertFalse(
            shouldCleanUpAfterArchive(
                saveAsCbz = true,
                archiveCommitted = true,
                archiveExists = true,
                archiveSize = 0L,
            ),
        )
        assertTrue(
            shouldCleanUpAfterArchive(
                saveAsCbz = true,
                archiveCommitted = true,
                archiveExists = true,
                archiveSize = 4096L,
            ),
        )
    }
}
