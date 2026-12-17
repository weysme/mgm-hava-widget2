package com.example.mgmhava

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class LocationEntry(val il: String, val ilce: String = "") {
    fun displayName(): String = if (ilce.isBlank() || ilce.equals(il, true)) il else "$ilce, $il"
    fun shortName(): String = if (ilce.isBlank() || ilce.equals(il, true)) il else ilce
}

object MgmStorage {
    private const val PREF_NAME = "mgm_hava_prefs"
    private const val KEY_LOCATIONS = "saved_locations_v2"
    private const val KEY_CITY_INDEX = "current_city_index"
    private const val KEY_OPACITY = "widget_opacity_pct"
    private const val KEY_DYNAMIC_BG = "dynamic_bg_enabled"
    private const val KEY_WARN_NOTIF = "warn_notif_enabled"
    private const val KEY_STATUS_BAR = "status_bar_temp_enabled"
    private const val KEY_CUSTOM_ALARM = "custom_weather_alarm_enabled"
    private const val KEY_MORNING_SUMMARY = "morning_summary_enabled"
    private const val KEY_REFRESH_MINUTES = "refresh_interval_minutes"
    private const val KEY_FONT_SCALE = "widget_font_scale_v2"
    private const val KEY_ICON_SCALE = "widget_icon_scale"
    private const val KEY_LAST_WARN = "last_warn_signature"
    private const val KEY_LAST_ALARM = "last_custom_alarm_sig"
    private const val KEY_DAILY_TEMPS = "daily_temp_history"

    private fun prefs(context: Context) = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getLocations(context: Context): List<LocationEntry> {
        val raw = prefs(context).getString(KEY_LOCATIONS, null)
        if (raw.isNullOrBlank()) return listOf(LocationEntry("Afyonkarahisar", "Merkez"))
        val list = mutableListOf<LocationEntry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val il = obj.optString("il").trim()
                val ilce = obj.optString("ilce").trim()
                if (il.isNotEmpty()) list.add(LocationEntry(il, ilce))
            }
        } catch (_: Exception) {}
        return if (list.isEmpty()) listOf(LocationEntry("Afyonkarahisar", "Merkez")) else list
    }

    fun saveLocations(context: Context, list: List<LocationEntry>) {
        val finalList = if (list.isEmpty()) listOf(LocationEntry("Afyonkarahisar", "Merkez")) else list
        val arr = JSONArray()
        finalList.forEach { arr.put(JSONObject().apply { put("il", it.il); put("ilce", it.ilce) }) }
        val idx = getCityIndex(context).coerceIn(0, finalList.size - 1)
        prefs(context).edit().putString(KEY_LOCATIONS, arr.toString()).putInt(KEY_CITY_INDEX, idx).apply()
    }

    fun addLocation(context: Context, il: String, ilce: String = "") {
        val cleanIl = il.trim(); val cleanIlce = ilce.trim()
        if (cleanIl.isEmpty()) return
        val list = getLocations(context).toMutableList()
        val existingIdx = list.indexOfFirst { it.il.equals(cleanIl, true) && it.ilce.equals(cleanIlce, true) }
        if (existingIdx >= 0) setCityIndex(context, existingIdx)
        else { list.add(LocationEntry(cleanIl, cleanIlce)); saveLocations(context, list); setCityIndex(context, list.size - 1) }
    }

    fun removeLocationAt(context: Context, index: Int) {
        val list = getLocations(context).toMutableList()
        if (list.size <= 1 || index !in list.indices) return
        list.removeAt(index); saveLocations(context, list)
    }

    fun getCityIndex(context: Context): Int = prefs(context).getInt(KEY_CITY_INDEX, 0)
    fun setCityIndex(context: Context, index: Int) {
        val list = getLocations(context)
        prefs(context).edit().putInt(KEY_CITY_INDEX, ((index % list.size) + list.size) % list.size).apply()
    }
    fun cycleCity(context: Context, delta: Int): LocationEntry {
        val list = getLocations(context)
        if (list.size <= 1) return list.first()
        val next = ((getCityIndex(context) + delta) % list.size + list.size) % list.size
        prefs(context).edit().putInt(KEY_CITY_INDEX, next).apply()
        return list[next]
    }
    fun getCurrentLocation(context: Context): LocationEntry {
        val list = getLocations(context)
        return list[getCityIndex(context).coerceIn(0, list.size - 1)]
    }

    fun getOpacityPercent(context: Context): Int = prefs(context).getInt(KEY_OPACITY, 100)
    fun setOpacityPercent(context: Context, pct: Int) = prefs(context).edit().putInt(KEY_OPACITY, pct.coerceIn(0, 100)).apply()
    fun isDynamicBgEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_DYNAMIC_BG, true)
    fun setDynamicBgEnabled(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_DYNAMIC_BG, enabled).apply()
    fun isWarnNotifEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_WARN_NOTIF, true)
    fun setWarnNotifEnabled(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_WARN_NOTIF, enabled).apply()
    fun isStatusBarTempEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_STATUS_BAR, true)
    fun setStatusBarTempEnabled(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_STATUS_BAR, enabled).apply()
    fun isCustomAlarmEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_CUSTOM_ALARM, true)
    fun setCustomAlarmEnabled(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_CUSTOM_ALARM, enabled).apply()
    fun isMorningSummaryEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_MORNING_SUMMARY, true)
    fun setMorningSummaryEnabled(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_MORNING_SUMMARY, enabled).apply()
    fun getRefreshMinutes(context: Context): Int = prefs(context).getInt(KEY_REFRESH_MINUTES, 5)
    fun setRefreshMinutes(context: Context, minutes: Int) = prefs(context).edit().putInt(KEY_REFRESH_MINUTES, minutes.coerceIn(5, 60)).apply()
    fun getFontScaleMode(context: Context): Int = prefs(context).getInt(KEY_FONT_SCALE, 2)
    fun setFontScaleMode(context: Context, mode: Int) = prefs(context).edit().putInt(KEY_FONT_SCALE, mode.coerceIn(0, 4)).apply()
    fun getFontMultiplier(context: Context): Float = when (getFontScaleMode(context)) {
        0 -> 0.76f
        1 -> 0.88f
        3 -> 1.12f
        4 -> 1.24f
        else -> 1.0f
    }
    fun getIconScaleMode(context: Context): Int = prefs(context).getInt(KEY_ICON_SCALE, 1)
    fun setIconScaleMode(context: Context, mode: Int) = prefs(context).edit().putInt(KEY_ICON_SCALE, mode.coerceIn(0, 2)).apply()
    fun getIconMultiplier(context: Context): Float = when (getIconScaleMode(context)) {
        0 -> 0.82f
        2 -> 1.16f
        else -> 1.0f
    }
    fun getLastWarnSignature(context: Context): String = prefs(context).getString(KEY_LAST_WARN, "") ?: ""
    fun setLastWarnSignature(context: Context, sig: String) = prefs(context).edit().putString(KEY_LAST_WARN, sig).apply()
    fun getLastAlarmSignature(context: Context): String = prefs(context).getString(KEY_LAST_ALARM, "") ?: ""
    fun setLastAlarmSignature(context: Context, sig: String) = prefs(context).edit().putString(KEY_LAST_ALARM, sig).apply()

    fun saveTodayTempAndCompare(context: Context, locKey: String, currentTemp: Double): String {
        if (currentTemp.isNaN()) return ""
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val todayStr = dateFmt.format(Date())
        val yestStr = dateFmt.format(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.time)
        val obj = try { JSONObject(prefs(context).getString(KEY_DAILY_TEMPS, "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        val yestTemp = obj.optDouble("${locKey}_$yestStr", Double.NaN)
        obj.put("${locKey}_$todayStr", currentTemp)
        prefs(context).edit().putString(KEY_DAILY_TEMPS, obj.toString()).apply()
        if (yestTemp.isNaN()) return ""
        val diff = Math.round(currentTemp - yestTemp).toInt()
        return when { diff > 0 -> "Düne göre +${diff}° sıcak"; diff < 0 -> "Düne göre ${diff}° soğuk"; else -> "Dünle aynı" }
    }
}
