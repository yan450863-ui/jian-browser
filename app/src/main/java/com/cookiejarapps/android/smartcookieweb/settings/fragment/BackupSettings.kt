// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.settings.fragment

/** 2.54 wrote unescaped quoted text separated by '='. Never guess a type from the value. */
internal object BackupSettings {
    fun typeFor(key: String): String? = when (key) {
        "save_bookmark_folder_id" -> "long"
        "font_size_factor" -> "float"
        "jian_keep_alive_tab_ids" -> "string_set"
        "search_engine", "toolbar_position", "tablet_toolbar_position", "homepage_type",
        "web_theme_choice", "homepage_background_choice", "bookmark_sort_type", "jian_addon_sort" -> "int"
        "custom_search_engine_url", "homepage_url", "homepage_background_url", "collection_name",
        "collection_user", "bar_addons_list" -> "string"
        "save_bookmark_folder", "shortcut_drawer", "first_launch", "jian_safety_mode", "java_script_enabled",
        "show_addons_in_bar", "custom_search_engine", "jian_darken_light_pages", "launch_in_app",
        "custom_addon_bool", "shown_disclaimer", "auto_font_size", "hide_url_bar", "stack_from_bottom",
        "show_tabs_in_grid", "tablet_tabs_in_grid", "jian_normal_manual_tab_order", "jian_private_manual_tab_order",
        "jian_background_tab_sleep", "jian_save_site_passwords", "swipe_to_refresh", "jian_swipe_toolbar_tabs",
        "remote_debugging", "prompt_external_downloader", "show_url_protocol", "search_suggestions",
        "safe_browsing", "tracking_protection", "show_shortcuts", "load_shortcut_icons", "trust_third_party_certs" -> "boolean"
        else -> null
    }

    private val tabId = Regex("[A-Za-z0-9_-]+")
    private val entry = Regex(""""([a-z0-9_]+)"="([^"]*)"""")

    fun isLegacy(text: String) = text.startsWith('{') && entry.matchesAt(text, 1)

    fun readLegacy(text: String): Map<String, Any> {
        require(text.startsWith("{\"") && text.endsWith("\"}"))
        val result = linkedMapOf<String, Any>()
        var position = 1
        while (position < text.lastIndex) {
            val match = requireNotNull(entry.matchAt(text, position))
            val (key, raw) = match.destructured
            require(key !in result)
            result[key] = when (typeFor(key)) {
                "boolean" -> raw.toBooleanStrict()
                "long" -> raw.toLong()
                "float" -> raw.toFloat().also { require(it.isFinite()) }
                "int" -> raw.toInt()
                "string" -> raw
                "string_set" -> {
                    require(raw.startsWith('[') && raw.endsWith(']'))
                    val ids = raw.drop(1).dropLast(1)
                    if (ids.isEmpty()) emptySet<String>() else ids.split(", ").onEach { require(tabId.matches(it)) }.toSet()
                }
                else -> error("Unknown legacy preference")
            }
            position = match.range.last + 1
            if (position == text.lastIndex) break
            require(text[position++] == ',' && position < text.lastIndex)
        }
        return result
    }
}
