package com.hippo.ehviewer.client.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UConfigFormParserTest {
    private val sampleHtml = """
        <html>
        <body>
          <form action="uconfig.php" method="post">
            <select name="profile_set">
              <option value="1" selected="selected">Default Profile</option>
              <option value="2">Mobile Wi-Fi</option>
            </select>
          </form>
          <form action="uconfig.php" method="post">
            <input type="hidden" name="unknown_token" value="keep_me_42" />
            <input type="radio" name="xr" id="xr_0" value="0" checked="checked" /><label for="xr_0">Auto</label>
            <input type="radio" name="xr" id="xr_1" value="1" /><label for="xr_1">800x</label>
            <input type="radio" name="xr" id="xr_3" value="3" /><label for="xr_3">1280x</label>
            <input type="radio" name="xr" id="xr_4" value="4" disabled="disabled" /><label for="xr_4">1920x</label>

            <input type="radio" name="uh" id="uh_0" value="0" checked /><label for="uh_0">Any client</label>
            <input type="radio" name="uh" id="uh_1" value="1" /><label for="uh_1">Default port only</label>

            <select name="co">
              <option value="" selected>Auto-Detect</option>
              <option value="JP">Asia</option>
              <option value="US">North America</option>
            </select>

            <input type="checkbox" name="xl_1024" id="xl_1024" value="on" checked="checked" />
            <input type="checkbox" name="xl_1034" id="xl_1034" value="on" />
            <input type="checkbox" name="ct_misc" value="1" checked />

            <textarea name="xu">spammer1&#10;spammer2</textarea>
            <input type="text" name="favorite_0" value="Favorites 0" />
            <input type="text" name="favorite_1" value="Favorites 1" />
            <input type="text" name="rx" value="1280" />

            <input type="radio" name="cs" id="cs_0" value="0" checked /><label for="cs_0">Oldest</label>
            <input type="radio" name="cs" id="cs_1" value="1" /><label for="cs_1">Recent</label>

            <input type="submit" name="apply" value="Apply" />
          </form>
        </body>
        </html>
    """.trimIndent()

    @Test
    fun parseExtractsMainFormAndPreservesDisabledAndProfile() {
        val snapshot = UConfigFormParser.parse(sampleHtml)
        assertNotNull(snapshot)
        snapshot!!

        assertEquals("Default Profile", snapshot.profileName)
        assertEquals(2, snapshot.profiles.size)
        assertEquals("1", snapshot.selectedProfileValue)
        assertEquals("Mobile Wi-Fi", snapshot.profiles[1].label)
        assertEquals("0", snapshot.currentValue("xr"))
        assertEquals("", snapshot.currentValue("co"))
        assertEquals("spammer1\nspammer2", snapshot.textAreas["xu"])
        assertEquals(4, snapshot.radioGroups["xr"]?.size)
        assertTrue(snapshot.radioGroups["xr"]?.last()?.disabled == true)
        assertEquals(10, snapshot.favoriteCategories.size)
        assertEquals("Favorites 0", snapshot.favoriteCategories[0])
        assertEquals("Favorites 1", snapshot.favoriteCategories[1])
        assertEquals("", snapshot.favoriteCategories[2])
        assertEquals("Japanese · Translated", snapshot.checkboxFields["xl_1024"]?.label)
        assertEquals("Chinese · Translated", snapshot.checkboxFields["xl_1034"]?.label)
    }

    @Test
    fun buildPostParamsOverridesEditedFieldsWhilePreservingUnknownFields() {
        val snapshot = UConfigFormParser.parse(sampleHtml)!!
        val postParams = UConfigFormParser.buildPostParams(
            snapshot = snapshot,
            overrides = UConfigOverrides(
                singleValues = mapOf(
                    "xr" to "3",
                    "uh" to "1",
                    "co" to "JP",
                    "xu" to "spammer1\nnew_bad_user",
                    "cs" to "1",
                ),
                checkboxValues = mapOf(
                    "xl_1024" to false,
                    "xl_1034" to true,
                ),
            ),
        )

        val map = postParams.toMap()
        // 修改过的字段生效
        assertEquals("3", map["xr"])
        assertEquals("1", map["uh"])
        assertEquals("JP", map["co"])
        assertEquals("spammer1\nnew_bad_user", map["xu"])
        assertEquals("1", map["cs"])
        assertFalse("xl_1024" in map)
        assertEquals("on", map["xl_1034"])
        assertEquals("Apply", map["apply"])

        // 未建模/未修改字段必须原样保留，不能被服务端清零
        assertEquals("keep_me_42", map["unknown_token"])
        assertEquals("1", map["ct_misc"])
        assertEquals("1280", map["rx"])
        assertEquals("Favorites 0", map["favorite_0"])
        assertFalse("profile_set" in map)
    }

    @Test
    fun buildSwitchProfileParamsAndRenameFavorites() {
        val switchParams = UConfigFormParser.buildSwitchProfileParams("2").toMap()
        assertEquals("2", switchParams["profile_set"])
        assertEquals("select", switchParams["profile_action"])

        val snapshot = UConfigFormParser.parse(sampleHtml)!!
        val renamed = UConfigFormParser.buildPostParams(
            snapshot = snapshot,
            overrides = UConfigOverrides(
                singleValues = mapOf("favorite_0" to "My Top Picks", "favorite_5" to "Archive"),
            ),
        ).toMap()
        assertEquals("My Top Picks", renamed["favorite_0"])
        assertEquals("Favorites 1", renamed["favorite_1"])
        assertEquals("Archive", renamed["favorite_5"])
    }

    @Test
    fun parsePreservesRawAngleBracketInQuotedValueAndExcludesDisabledControls() {
        val trickyHtml = """
            <html><body>
            <form action="uconfig.php" method="post">
              <input type="radio" name="xr" id="xr_0" value="0" checked="checked" />
              <input type="radio" name="locked_radio" value="9" checked="checked" disabled="disabled" />
              <input type="checkbox" name="locked_cb" value="on" checked disabled />
              <input type="text" name="locked_text" value="do_not_submit" disabled />
              <select name="locked_select" disabled>
                <option value="A" selected>Alpha</option>
              </select>
              <textarea name="locked_area" disabled>ignored</textarea>
              <input type="text" name="favorite_0" value="A > B => C" />
              <input type="text" value="Solo > One" name="favorite_1" />
              <input type="submit" name="apply" value="Apply" />
            </form>
            </body></html>
        """.trimIndent()

        val snapshot = UConfigFormParser.parse(trickyHtml)
        assertNotNull(snapshot)
        snapshot!!

        // 引号内合法的原始 > 不得截断属性值，后续字段名也不得丢失
        assertEquals("A > B => C", snapshot.favoriteCategories[0])
        assertEquals("Solo > One", snapshot.favoriteCategories[1])

        // 已选但禁用的控件可供 UI 展示，但绝不能加入提交参数
        assertTrue(snapshot.radioGroups["locked_radio"]?.firstOrNull()?.disabled == true)
        assertTrue(snapshot.checkboxFields["locked_cb"]?.disabled == true)

        val params = UConfigFormParser.buildPostParams(
            snapshot = snapshot,
            overrides = UConfigOverrides(
                singleValues = mapOf("xr" to "0", "locked_radio" to "9"),
                checkboxValues = mapOf("locked_cb" to true),
            ),
        ).toMap()

        assertEquals("A > B => C", params["favorite_0"])
        assertEquals("Solo > One", params["favorite_1"])
        assertFalse("locked_radio" in params)
        assertFalse("locked_cb" in params)
        assertFalse("locked_text" in params)
        assertFalse("locked_select" in params)
        assertFalse("locked_area" in params)
    }

    @Test
    fun parseReturnsNullOnMalformedUnclosedInputTag() {
        val brokenHtml = """
            <form action="uconfig.php" method="post">
              <input type="radio" name="xr" value="0" checked />
              <input type="text" name="favorite_0" value="unclosed quote >
              <input type="submit" name="apply" value="Apply" />
            </form>
        """.trimIndent()

        assertNull(UConfigFormParser.parse(brokenHtml))
    }

    @Test
    fun clearConfirmedOverridesPreservesEditsMadeDuringSave() {
        val current = mutableMapOf(
            "xr" to "3",
            "favorite_0" to "Edited During Save",
            "favorite_1" to "Brand New Field",
        )
        val submitted = mapOf(
            "xr" to "3",
            "favorite_0" to "Old Value Sent",
        )

        clearConfirmedOverrides(current, submitted)

        assertFalse("xr" in current)
        assertEquals("Edited During Save", current["favorite_0"])
        assertEquals("Brand New Field", current["favorite_1"])
    }
}
