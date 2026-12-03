package com.hippo.ehviewer.client.data

import org.junit.Assert.assertEquals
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
}
