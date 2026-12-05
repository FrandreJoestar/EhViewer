package com.hippo.ehviewer.client.parser

import com.hippo.ehviewer.client.MyTagsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MyTagsParserTest {
    private val sampleHtml = """
        <html>
        <head>
          <script>
            var apiuid = 123456;
            var apikey = "a1b2c3d4e5f60718293a";
            var tagset = 2;
          </script>
        </head>
        <body>
          <form action="mytags" method="post">
            <select onchange="document.location='mytags?tagset='+this.value">
              <option value="1">Tagset #1 (0)</option>
              <option value="2" selected="selected">Tagset #2 (2)</option>
            </select>
            <input type="checkbox" id="tagset_enable" name="tagset_enable" checked="checked" />
            <input type="text" id="tagcolor" name="tagset_color" value="#3399FF" />
          </form>
          <form action="mytags" method="post">
            <div id="usertag_1001">
              <div id="tagpreview_1001" title="female:catgirl">female:catgirl</div>
              <input type="checkbox" id="tagwatch_1001" checked="checked" />
              <input type="checkbox" id="taghide_1001" />
              <input type="text" id="tagcolor_1001" value="#ff6688" />
              <input type="text" id="tagweight_1001" value="35" />
            </div>
            <div id="usertag_1002">
              <div id="tagpreview_1002" title="male:guro">male:guro</div>
              <input type="checkbox" id="tagwatch_1002" />
              <input type="checkbox" id="taghide_1002" checked />
              <input type="text" id="tagcolor_1002" value="" />
              <input type="text" id="tagweight_1002" value="-50" />
            </div>
          </form>
        </body>
        </html>
    """.trimIndent()

    @Test
    fun parseExtractsCredentialsTagsetsAndRules() {
        val page = MyTagsParser.parse(sampleHtml)

        assertEquals(123456L, page.apiUid)
        assertEquals("a1b2c3d4e5f60718293a", page.apiKey)
        assertEquals(2, page.tagsetId)
        assertTrue(page.tagsetEnabled)
        assertEquals("#3399FF", page.tagsetColorHex)
        assertEquals(2, page.tagsets.size)
        assertEquals("Tagset #2 (2)", page.tagsets[1].name)
        assertEquals(2, page.tags.size)

        val first = page.tags[0]
        assertEquals(1001L, first.tagId)
        assertEquals("female:catgirl", first.name)
        assertTrue(first.watched)
        assertFalse(first.hidden)
        assertEquals("#FF6688", first.colorHex)
        assertEquals(35, first.weight)

        val second = page.tags[1]
        assertEquals(1002L, second.tagId)
        assertEquals("male:guro", second.name)
        assertFalse(second.watched)
        assertTrue(second.hidden)
        assertNull(second.colorHex)
        assertEquals(-50, second.weight)
    }

    @Test
    fun resolveHighlightColorPicksHighestWeightWatchedTag() {
        val page = MyTagsParser.parse(sampleHtml)
        val extra = MyTagRule(
            tagId = 1003L,
            name = "language:chinese",
            watched = true,
            hidden = false,
            colorHex = null,
            weight = 10,
        )
        val rules = (page.tags + extra).associateBy { it.normalizedName }

        // 仅命中未设色的关注标签时回退到 Tagset 默认色
        assertEquals(
            "#3399FF",
            resolveHighlightColorHex(listOf("language:chinese", "male:guro"), rules, page.tagsetColorHex),
        )
        // 同时命中高权重标签时优先使用高权重标签的颜色
        assertEquals(
            "#FF6688",
            resolveHighlightColorHex(listOf("language:chinese", "FEMALE:CATGIRL"), rules, page.tagsetColorHex),
        )
        // 未命中任何关注标签返回 null
        assertNull(resolveHighlightColorHex(listOf("male:guro", "misc:other"), rules, page.tagsetColorHex))
    }

    @Test
    fun colorHelpersValidateHexAndContrast() {
        assertEquals("#AABBCC", MyTagsParser.normalizeHexColor("aabbcc"))
        assertNull(MyTagsParser.normalizeHexColor("#default"))
        assertEquals(0xFF111111.toInt(), MyTagsParser.contrastTextArgb(0xFFFFFFFF.toInt()))
        assertEquals(0xFFFFFFFF.toInt(), MyTagsParser.contrastTextArgb(0xFF111111.toInt()))
    }

    @Test
    fun pageJsonRoundTripPreservesTagsetsAndRules() {
        val page = MyTagsParser.parse(sampleHtml)
        val encoded = MyTagsStore.encodePageToJson(page)
        val decoded = MyTagsStore.decodePageFromJson(encoded)
        assertEquals(page, decoded)
    }
}
