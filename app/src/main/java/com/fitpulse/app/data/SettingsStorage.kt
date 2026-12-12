package com.fitpulse.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Локальные настройки: адрес API GLM, API-ключ и модель.
 * Всё хранится в SharedPreferences на устройстве; ключ не покидает телефон,
 * кроме запросов напрямую к выбранному API.
 */
class SettingsStorage(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("fitpulse_settings", Context.MODE_PRIVATE)

    val apiUrl = MutableStateFlow(prefs.getString(KEY_URL, DEFAULT_URL) ?: DEFAULT_URL)
    val apiKey = MutableStateFlow(prefs.getString(KEY_KEY, "") ?: "")
    val model = MutableStateFlow(prefs.getString(KEY_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL)

    fun setApiUrl(value: String) {
        prefs.edit().putString(KEY_URL, value).apply()
        apiUrl.value = value
    }

    fun setApiKey(value: String) {
        prefs.edit().putString(KEY_KEY, value).apply()
        apiKey.value = value
    }

    fun setModel(value: String) {
        prefs.edit().putString(KEY_MODEL, value).apply()
        model.value = value
    }

    companion object {
        const val DEFAULT_URL = "https://api.z.ai/api/paas/v4/"
        const val DEFAULT_MODEL = "glm-4.6"
        private const val KEY_URL = "api_url"
        private const val KEY_KEY = "api_key"
        private const val KEY_MODEL = "model"
    }
}
