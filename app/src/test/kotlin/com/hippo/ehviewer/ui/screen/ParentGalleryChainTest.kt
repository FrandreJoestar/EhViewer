package com.hippo.ehviewer.ui.screen

import com.ehviewer.core.model.BaseGalleryInfo
import com.ehviewer.core.model.GalleryCommentList
import com.ehviewer.core.model.GalleryDetail
import com.hippo.ehviewer.client.parser.GalleryDetailUrlParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParentGalleryChainTest {
    private fun tokenFor(gid: Long): String = "%010x".format(gid)

    private fun urlFor(gid: Long): String = "https://e-hentai.org/g/$gid/${tokenFor(gid)}/"

    private fun fakeDetail(gid: Long, parentGid: Long?): GalleryDetail = GalleryDetail(
        galleryInfo = BaseGalleryInfo(gid = gid, token = tokenFor(gid), title = "Gallery #$gid"),
        parent = parentGid?.let(::urlFor),
        tagGroups = emptyList(),
        comments = GalleryCommentList(emptyList(), false),
        previewList = emptyList(),
    )

    @Test
    fun collectsFullParentChainInOrder() = runBlocking {
        val graph = mapOf(
            200L to fakeDetail(200L, 150L),
            150L to fakeDetail(150L, 100L),
            100L to fakeDetail(100L, null),
        )
        val collected = mutableListOf<ParentVersionEntry>()
        val outcome = collectParentGalleryChain(
            rootGid = 300L,
            initialParentUrl = urlFor(200L),
            fetchDetail = { gid, _ -> graph.getValue(gid) },
            onEntry = { collected.add(it) },
        )
        assertNull(outcome.error)
        assertEquals(3, outcome.completedCount)
        assertEquals(listOf(200L, 150L, 100L), collected.map { it.detail.gid })
        assertEquals(listOf(1, 2, 3), collected.map { it.generation })
    }

    @Test
    fun stopsOnCycleAndRespectsMaxDepth() = runBlocking {
        val cyclic = mapOf(
            2L to fakeDetail(2L, 3L),
            3L to fakeDetail(3L, 2L),
        )
        val cycleEntries = mutableListOf<ParentVersionEntry>()
        val cycleOutcome = collectParentGalleryChain(
            rootGid = 1L,
            initialParentUrl = urlFor(2L),
            fetchDetail = { gid, _ -> cyclic.getValue(gid) },
            onEntry = { cycleEntries.add(it) },
        )
        assertNull(cycleOutcome.error)
        assertEquals(listOf(2L, 3L), cycleEntries.map { it.detail.gid })

        val depthEntries = mutableListOf<ParentVersionEntry>()
        val depthOutcome = collectParentGalleryChain(
            rootGid = 100L,
            initialParentUrl = urlFor(99L),
            maxDepth = 3,
            fetchDetail = { gid, _ -> fakeDetail(gid, gid - 1) },
            onEntry = { depthEntries.add(it) },
        )
        assertNull(depthOutcome.error)
        assertEquals(3, depthOutcome.completedCount)
        assertEquals(listOf(99L, 98L, 97L), depthEntries.map { it.detail.gid })
    }

    @Test
    fun preservesEarlierEntriesOnErrorAndRethrowsCancellation() = runBlocking {
        val partial = mutableListOf<ParentVersionEntry>()
        val outcome = collectParentGalleryChain(
            rootGid = 10L,
            initialParentUrl = urlFor(9L),
            fetchDetail = { gid, _ ->
                if (gid == 9L) {
                    fakeDetail(9L, 8L)
                } else {
                    error("network fail")
                }
            },
            onEntry = { partial.add(it) },
        )
        assertEquals(1, outcome.completedCount)
        assertEquals(listOf(9L), partial.map { it.detail.gid })
        assertNotNull(outcome.error)

        var cancelled = false
        try {
            collectParentGalleryChain(
                rootGid = 10L,
                initialParentUrl = urlFor(9L),
                parseParent = { GalleryDetailUrlParser.parse(it, strict = false) },
                fetchDetail = { _, _ -> throw CancellationException("sheet closed") },
                onEntry = {},
            )
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }
}
