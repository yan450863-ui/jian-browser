package com.cookiejarapps.android.smartcookieweb.settings.fragment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupSettingsTest {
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
