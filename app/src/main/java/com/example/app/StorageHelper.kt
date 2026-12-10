package com.example.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class ShortcutItem(val title: String, val url: String)

class StorageHelper(context: Context) {
    private val prefs = context.getSharedPreferences("blite_prefs", Context.MODE_PRIVATE)

    var searchEngineIndex: Int
        get() = prefs.getInt("search_engine", 0)
        set(v) = prefs.edit().putInt("search_engine", v).apply()

    var useAmoledPure: Boolean
        get() = prefs.getBoolean("use_amoled", false)
        set(v) = prefs.edit().putBoolean("use_amoled", v).apply()

    var forceDarkWeb: Boolean
        get() = prefs.getBoolean("force_dark_web", true)
        set(v) = prefs.edit().putBoolean("force_dark_web", v).apply()

    var desktopMode: Boolean
        get() = prefs.getBoolean("desktop_mode", false)
        set(v) = prefs.edit().putBoolean("desktop_mode", v).apply()

    var adBlockEnabled: Boolean
        get() = prefs.getBoolean("adblock_enabled", true)
        set(v) = prefs.edit().putBoolean("adblock_enabled", v).apply()

    var voiceAutoSend: Boolean
        get() = prefs.getBoolean("voice_auto_send", false)
        set(v) = prefs.edit().putBoolean("voice_auto_send", v).apply()

    var homeTitle: String
        get() = prefs.getString("home_title", "Blite") ?: "Blite"
        set(v) = prefs.edit().putString("home_title", v.ifBlank { "Blite" }).apply()

    var navIconSpacingDp: Int
        get() = prefs.getInt("nav_icon_spacing_dp", 0)
        set(v) = prefs.edit().putInt("nav_icon_spacing_dp", v).apply()

    fun getSearchEngineName(): String = when (searchEngineIndex) {
        1 -> "DuckDuckGo"
        2 -> "Brave"
        3 -> "Bing"
        else -> "Google"
    }

    fun buildSearchUrl(query: String): String {
        val q = android.net.Uri.encode(query.trim())
        return when (searchEngineIndex) {
            1 -> "https://duckduckgo.com"
            2 -> "https://brave.com"
            3 -> "https://bing.com"
            else -> "https://google.com"
        }
    }

    fun getShortcuts(): MutableList<ShortcutItem> {
        val raw = prefs.getString("shortcuts_json", null)
        val list = mutableListOf<ShortcutItem>()
        if (raw == null) {
            list.add(ShortcutItem("ChatGPT", "https://chatgpt.com"))
            list.add(ShortcutItem("Claude", "https://claude.ai"))
            list.add(ShortcutItem("Gemini", "https://google.com"))
            saveShortcuts(list)
            return list
        }
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(ShortcutItem(obj.getString("t"), obj.getString("u")))
            }
        } catch (_: Exception) { }
        return list
    }

    fun saveShortcuts(list: List<ShortcutItem>) {
        val arr = JSONArray()
        for (item in list) {
            val obj = JSONObject()
            obj.put("t", item.title)
            obj.put("u", item.url)
            arr.put(obj)
        }
        prefs.edit().putString("shortcuts_json", arr.toString()).apply()
    }

    fun addShortcut(title: String, url: String) {
        val list = getShortcuts()
        val fixedUrl = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        list.add(ShortcutItem(title.ifBlank { fixedUrl }, fixedUrl))
        saveShortcuts(list)
    }

    fun removeShortcut(index: Int) {
        val list = getShortcuts()
        if (index in list.indices) {
            list.removeAt(index)
            saveShortcuts(list)
        }
    }

    fun addHistory(title: String, url: String) {
        if (url.isBlank() || url == "about:blank") return
        val arr = try {
            JSONArray(prefs.getString("history_json", "[]"))
        } catch (_: Exception) { JSONArray() }
        val next = JSONArray()
        val obj = JSONObject().put("t", title.ifBlank { url }).put("u", url)
        next.put(obj)
        for (i in 0 until minOf(arr.length(), 49)) {
            next.put(arr.getJSONObject(i))
        }
        prefs.edit().putString("history_json", next.toString()).apply()
    }

    fun getHistory(): List<ShortcutItem> {
        val list = mutableListOf<ShortcutItem>()
        try {
            val arr = JSONArray(prefs.getString("history_json", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(ShortcutItem(o.getString("t"), o.getString("u")))
            }
        } catch (_: Exception) { }
        return list
    }

    fun clearHistory() {
        prefs.edit().remove("history_json").apply()
    }
}
