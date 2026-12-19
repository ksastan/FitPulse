package com.fitpulse.app.data

import android.content.Context
import com.fitpulse.app.health.ActivityEntry
import com.fitpulse.app.health.Intensity
import com.fitpulse.app.health.durationMs
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow

class SettingsStorage(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("fitpulse_settings", Context.MODE_PRIVATE)

    val maxHr = MutableStateFlow(prefs.getInt("max_hr", 0).takeIf { it in 100..250 })

    fun setMaxHr(value: Int?) {
        require(value == null || value in 100..250)
        prefs.edit().putInt("max_hr", value ?: 0).apply()
        maxHr.value = value
    }

    // Overrides stay local. Editing the time interval invalidates an old estimate.
    private fun intensityKey(row: ActivityEntry): String {
        val id = row.localId?.let { "local-$it" } ?: "hc-${row.external?.id}-${row.type}"
        return "intensity-$id-${row.start.toEpochMilli()}-${row.end.toEpochMilli()}"
    }

    fun intensity(row: ActivityEntry): Intensity? {
        val raw = prefs.getString(intensityKey(row), null)?.split(',') ?: return null
        if (raw.size != 2) return null
        return Intensity(raw[0].toLongOrNull() ?: return null, raw[1].toLongOrNull() ?: return null)
            .takeIf { it.fits(row.durationMs) }
    }

    fun saveIntensity(row: ActivityEntry, value: Intensity?) {
        require(value == null || value.fits(row.durationMs))
        prefs.edit().putString(intensityKey(row), value?.let { "${it.moderate},${it.vigorous}" }).apply()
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
}
