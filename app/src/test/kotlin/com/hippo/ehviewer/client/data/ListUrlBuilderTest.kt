package com.hippo.ehviewer.client.data

import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.parser.GalleryListUrlParser
import com.hippo.ehviewer.gallery.computeByteBufferSha1
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListUrlBuilderTest {

    @Test
    fun `formatTagQueryForNonH quotes only multi-word tag body while keeping namespace intact`() {
        assertEquals("parody:\"blue archive$\"", formatTagQueryForNonH("parody:blue archive"))
        assertEquals("parody:\"blue archive$\"", formatTagQueryForNonH("parody:\"blue archive\""))
        assertEquals("parody:\"blue archive$\"", formatTagQueryForNonH("parody:blue archive$"))
        assertEquals("language:chinese$", formatTagQueryForNonH("language:chinese"))
        assertEquals("female:catgirl$", formatTagQueryForNonH("female:catgirl$"))
        assertEquals("\"multi word plain\"", formatTagQueryForNonH("multi word plain"))
        assertEquals("plain", formatTagQueryForNonH("plain"))
    }

    @Test
    fun `formatUploaderQueryForNonH formats single and multi-word uploader names`() {
        assertEquals("uploader:alice", formatUploaderQueryForNonH("alice"))
        assertEquals("uploader:\"alice bob\"", formatUploaderQueryForNonH("alice bob"))
        assertEquals("uploader:\"alice bob\"", formatUploaderQueryForNonH("\"alice bob\""))
    }

    @Test
    fun `buildImageSearchUrl and parser support coverOnly flag`() {
        val urlWithCovers = buildImageSearchUrl(
            host = EhUrl.DOMAIN_E,
            hash = "93baceece8",
            coverOnly = true,
            nonHMode = false,
        )
        assertTrue(urlWithCovers.contains("f_shash=93baceece8"))
        assertTrue(urlWithCovers.contains("fs_covers=on"))

        val parsed = GalleryListUrlParser.parse(urlWithCovers)
        assertNotNull(parsed)
        assertEquals(ListUrlBuilder.MODE_IMAGE_SEARCH, parsed!!.mode)
        assertEquals("93baceece8", parsed.hash)
        assertTrue(parsed.coverOnly)

        val urlWithoutCovers = buildImageSearchUrl(
            host = EhUrl.DOMAIN_EX,
            hash = "93baceece8",
            coverOnly = false,
            nonHMode = true,
        )
        assertFalse(urlWithoutCovers.contains("fs_covers="))
        assertTrue(urlWithoutCovers.contains("f_cats="))
        val parsedWithoutCovers = GalleryListUrlParser.parse(urlWithoutCovers)
        assertNotNull(parsedWithoutCovers)
        assertFalse(parsedWithoutCovers!!.coverOnly)
    }

    @Test
    fun `computeByteBufferSha1 computes standard lowercase hex digest`() {
        val buffer = ByteBuffer.wrap("abc".toByteArray(Charsets.UTF_8))
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", computeByteBufferSha1(buffer))
    }
}
