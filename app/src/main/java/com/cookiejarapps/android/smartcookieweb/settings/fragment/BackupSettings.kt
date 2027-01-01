// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.settings.fragment

import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonReader.Token
import com.squareup.moshi.JsonWriter
import okio.Buffer

internal object BackupSettings {
    fun typeFor(key: String): String? = when (key) {
        "save_bookmark_folder_id" -> "long"
        "font_size_factor" -> "float"
        "jian_keep_alive_tab_ids" -> "string_set"
        "search_engine", "toolbar_position", "tablet_toolbar_position", "homepage_type",
        "web_theme_choice", "homepage_background_choice", "bookmark_sort_type", "jian_addon_sort", "jian_page_gesture" -> "int"
        "custom_search_engine_url", "homepage_url", "homepage_background_url", "collection_name",
        "collection_user", "bar_addons_list" -> "string"
        "save_bookmark_folder", "shortcut_drawer", "first_launch", "jian_safety_mode", "java_script_enabled",
        "show_addons_in_bar", "custom_search_engine", "jian_darken_light_pages", "launch_in_app",
        "custom_addon_bool", "shown_disclaimer", "auto_font_size", "hide_url_bar", "stack_from_bottom",
        "show_tabs_in_grid", "tablet_tabs_in_grid", "jian_normal_manual_tab_order", "jian_private_manual_tab_order",
        "jian_background_tab_sleep", "jian_save_site_passwords", "swipe_to_refresh", "jian_swipe_toolbar_tabs",
        "jian_gestures", "jian_swipe_close_tabs", "remote_debugging", "prompt_external_downloader", "show_url_protocol", "search_suggestions",
        "safe_browsing", "tracking_protection", "show_shortcuts", "load_shortcut_icons", "trust_third_party_certs" -> "boolean"
        else -> null
    }

    fun encode(settings: Map<String, *>): String {
        val buffer = Buffer()
        JsonWriter.of(buffer).use { writer ->
            writer.beginObject().name("format").value(2L).name("values").beginObject()
            for ((key, value) in settings) {
                val type = when (value) {
                    is Boolean -> "boolean"
                    is Int -> "int"
                    is Long -> "long"
                    is Float -> "float"
                    is String -> "string"
                    is Set<*> -> "string_set"
                    else -> error("Unsupported preference")
                }
                require(typeFor(key)?.let { it == type } != false)
                writer.name(key).beginObject().name("type").value(type).name("value")
                when (value) {
                    is Set<*> -> {
                        writer.beginArray()
                        for (member in value) {
                            require(member is String)
                            writer.value(member)
                        }
                        writer.endArray()
                    }
                    is Boolean -> writer.value(value)
                    is Number -> writer.value(value)
                    is String -> writer.value(value)
                }
                writer.endObject()
            }
            writer.endObject().endObject()
        }
        return buffer.readUtf8()
    }

    fun decode(document: String): Map<String, Any> {
        val text = document.removePrefix("\uFEFF").trim()
        if (isLegacy(text)) return readLegacy(text)
        val result = linkedMapOf<String, Any>()
        JsonReader.of(Buffer().writeUtf8(text)).use { reader ->
            var formatSeen = false
            var valuesSeen = false
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "format" -> {
                        require(!formatSeen && reader.peek() == Token.NUMBER && reader.nextString() == "2")
                        formatSeen = true
                    }
                    "values" -> {
                        require(!valuesSeen)
                        valuesSeen = true
                        reader.beginObject()
                        while (reader.hasNext()) {
                            val key = reader.nextName()
                            require(key !in result)
                            result[key] = readEntry(key, reader)
                        }
                        reader.endObject()
                    }
                    else -> error("Unknown backup field")
                }
            }
            reader.endObject()
            require(formatSeen && valuesSeen && reader.peek() == Token.END_DOCUMENT)
        }
        return result
    }

    // Read numeric tokens as text so a folder ID never passes through a rounded Double.
    private fun readEntry(key: String, reader: JsonReader): Any {
        var type: String? = null
        var value: Any? = null
        var numeric = false
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "type" -> {
                    require(type == null && reader.peek() == Token.STRING)
                    type = reader.nextString()
                }
                "value" -> {
                    require(value == null)
                    value = when (reader.peek()) {
                        Token.BOOLEAN -> reader.nextBoolean()
                        Token.NUMBER -> reader.nextString().also { numeric = true }
                        Token.STRING -> reader.nextString()
                        Token.BEGIN_ARRAY -> {
                            reader.beginArray()
                            val members = linkedSetOf<String>()
                            while (reader.hasNext()) {
                                require(reader.peek() == Token.STRING)
                                members.add(reader.nextString())
                            }
                            reader.endArray()
                            members
                        }
                        else -> error("Invalid preference value")
                    }
                }
                else -> error("Unknown preference field")
            }
        }
        reader.endObject()
        val expected = typeFor(key)
        require(expected == null || type == expected)
        return when (type) {
            "int" -> (value as String).toInt()
            "long" -> (value as String).toLong()
            "float" -> (value as String).toFloat().also { require(it.isFinite()) }
            "string" -> (value as String).also { require(!numeric) }
            "boolean" -> value as Boolean
            "string_set" -> value as Set<*>
            else -> error("Unsupported preference type")
        }
    }

    // 2.54 wrote unescaped quoted text separated by '='. Never guess a type from the value.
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
