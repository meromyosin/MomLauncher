package com.momlauncher.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class FavoriteContact(
    val id: String,
    val name: String,
    val phone: String
)

data class LauncherSettings(
    val highContrastDark: Boolean = true,
    val textScale: Float = 1.25f,
    val speakOnTap: Boolean = true
)

class LauncherStorage(context: Context) {
    private val prefs = context.getSharedPreferences("mom_launcher_prefs", Context.MODE_PRIVATE)

    fun getContacts(): List<FavoriteContact> {
        val raw = prefs.getString("contacts_json", null) ?: return emptyList()
        val array = JSONArray(raw)
        val list = mutableListOf<FavoriteContact>()
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            list.add(
                FavoriteContact(
                    id = obj.getString("id"),
                    name = obj.getString("name"),
                    phone = obj.getString("phone")
                )
            )
        }
        return list
    }

    fun saveContacts(contacts: List<FavoriteContact>) {
        val array = JSONArray()
        contacts.forEach { c ->
            val obj = JSONObject()
            obj.put("id", c.id)
            obj.put("name", c.name)
            obj.put("phone", c.phone)
            array.put(obj)
        }
        prefs.edit().putString("contacts_json", array.toString()).apply()
    }

    fun getSettings(): LauncherSettings {
        return LauncherSettings(
            highContrastDark = prefs.getBoolean("high_contrast_dark", true),
            textScale = prefs.getFloat("text_scale", 1.25f),
            speakOnTap = prefs.getBoolean("speak_on_tap", true)
        )
    }

    fun saveSettings(settings: LauncherSettings) {
        prefs.edit()
            .putBoolean("high_contrast_dark", settings.highContrastDark)
            .putFloat("text_scale", settings.textScale)
            .putBoolean("speak_on_tap", settings.speakOnTap)
            .apply()
    }
}
