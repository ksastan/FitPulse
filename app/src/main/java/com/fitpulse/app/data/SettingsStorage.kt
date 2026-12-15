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

    val maxHr = MutableStateFlow(prefs.getInt("max_hr", 0).takeIf { it in 100..250 })

    fun setMaxHr(value: Int?) {
        require(value == null || value in 100..250)
        prefs.edit().putInt("max_hr", value ?: 0).apply()
        maxHr.value = value
    }

    fun regular() = Schedule.parse(prefs.getString("regular", null)) ?: Schedule()

    fun schedule(date: java.time.LocalDate = java.time.LocalDate.now()): Schedule {
        if (prefs.getString("week", null) == Schedule.week(date).toString()) {
            Schedule.parse(prefs.getString("once", null))?.let { return it }
        }
        return regular()
    }

    fun move(id: Long, target: Long, weekly: Boolean) {
        val now = java.time.LocalDate.now()
        val editor = prefs.edit()
        val current = schedule(now).move(id, target)
        if (weekly) editor.putString("regular", regular().move(id, target).order.joinToString(","))
        editor.putString("week", Schedule.week(now).toString())
            .putString("once", current.order.joinToString(",")).apply()
    }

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
