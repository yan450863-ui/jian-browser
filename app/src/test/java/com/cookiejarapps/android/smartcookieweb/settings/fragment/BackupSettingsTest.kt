package com.cookiejarapps.android.smartcookieweb.settings.fragment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupSettingsTest {
    @Test fun typedBackupRoundTripsAllKindsWithoutRoundingIdsOrSplittingText() {
        val original = mapOf(
            "save_bookmark_folder_id" to 9007199254740993L, "font_size_factor" to 1.25f,
            "toolbar_position" to 1, "show_shortcuts" to false,
            "collection_name" to "一行\n\"二行\"=a,b\\end", "jian_keep_alive_tab_ids" to setOf("1", "2"),
        )
        assertEquals(original, BackupSettings.decode(BackupSettings.encode(original)))
        assertEquals(mapOf("show_shortcuts" to true), BackupSettings.decode("""{"show_shortcuts"="true"}"""))
    }

    @Test fun rejectsWholeDocumentForInvalidLateEntryDuplicateOrTrailingData() {
        val first = """"show_shortcuts":{"type":"boolean","value":true}"""
        val start = """{"format":2,"values":{"""
        val valid = start + first + "}}"
        val invalid = listOf(
            valid.dropLast(1), valid + "{}", start + first + "," + first + "}}",
            start + first + ""","save_bookmark_folder_id":{"type":"long","value":9223372036854775808}}}""",
            start + first + ""","font_size_factor":{"type":"float","value":1e99}}}""",
            start + first + ""","collection_name":{"type":"string","value":1}}}""",
            start + first + ""","web_theme_choice":{"type":"boolean","value":false}}}""",
            start + first + ""","collection_name":{"type":"string","value":"a","value":"b"}}}""",
            """{"format":2.5,"values":{}}""",
        )
        for (text in invalid) assertTrue(text, runCatching { BackupSettings.decode(text) }.isFailure)
    }

    @Test fun legacyTypesComeFromTheKey() {
        val input = """{"save_bookmark_folder_id"="1798234567890","font_size_factor"="1.25","collection_user"="0012","show_shortcuts"="true","jian_keep_alive_tab_ids"="[abc-1, id_2]"}"""
        assertTrue(BackupSettings.isLegacy(input))
        val values = BackupSettings.readLegacy(input)
        assertEquals(1798234567890L, values["save_bookmark_folder_id"])
        assertEquals(1.25f, values["font_size_factor"])
        assertEquals("0012", values["collection_user"])
        assertEquals(true, values["show_shortcuts"])
        assertEquals(setOf("abc-1", "id_2"), values["jian_keep_alive_tab_ids"])
    }

    @Test fun treatsLegacyAddressesLiterallyAndDistinguishesTypedJson() {
        val text = """{"homepage_url"="https://example.com/a\b?q=a=b,c","jian_keep_alive_tab_ids"="[]"}"""
        assertEquals("""https://example.com/a\b?q=a=b,c""", BackupSettings.readLegacy(text)["homepage_url"])
        assertEquals(emptySet<String>(), BackupSettings.readLegacy(text)["jian_keep_alive_tab_ids"])
        assertFalse(BackupSettings.isLegacy("""{"format":2,"values":{}}"""))
    }

    @Test fun rejectsAmbiguousOrBrokenFiles() {
        listOf(
            """{"collection_name"="a"b"}""",
            """{"show_shortcuts"="false","save_bookmark_folder_id"="9223372036854775808"}""",
            """{"font_size_factor"="NaN"}""",
            """{"collection_user"="a","collection_user"="b"}""",
            """{"jian_keep_alive_tab_ids"="[a, bad item]"}""",
            """{"unknown_key"="123"}""",
        ).forEach { assertTrue(runCatching { BackupSettings.readLegacy(it) }.isFailure) }
    }
}
