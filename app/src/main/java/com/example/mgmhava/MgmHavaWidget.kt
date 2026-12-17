package com.example.mgmhava

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.net.Uri
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.pow
import kotlin.math.roundToInt

open class BaseMgmWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        MgmScheduler.triggerImmediateUpdate(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            "ACTION_REFRESH_MGM" -> MgmScheduler.triggerImmediateUpdate(context)
            "ACTION_PREV_CITY" -> { MgmStorage.cycleCity(context, -1); MgmScheduler.triggerImmediateUpdate(context) }
            "ACTION_NEXT_CITY" -> { MgmStorage.cycleCity(context, +1); MgmScheduler.triggerImmediateUpdate(context) }
        }
    }
}

class MgmHavaWidget : BaseMgmWidget()
class MgmSaatlikWidget : BaseMgmWidget()
class MgmSaat5GunWidget : BaseMgmWidget()
class MgmAyEvresiWidget : BaseMgmWidget()
class MgmTakvimWidget : BaseMgmWidget()
class MgmInceWidget : BaseMgmWidget()
class MgmMiniKareWidget : BaseMgmWidget()
class MgmNeonWidget : BaseMgmWidget()
class MgmPastelWidget : BaseMgmWidget()
class MgmZumrutWidget : BaseMgmWidget()
class MgmCamSaatAyWidget : BaseMgmWidget()

data class DayForecast(val dayShort: String, val icon: String, val minTemp: Int, val maxTemp: Int)
data class HourSlot(val timeText: String, val icon: String, val tempText: String, val tempVal: Double)
data class MgmWarningInfo(val level: String, val text: String, val bgRes: Int)

class MgmUpdateWorker(private val context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        MgmScheduler.scheduleNextRefresh(context)

        val trLocale = Locale("tr", "TR")
        val locEntry = MgmStorage.getCurrentLocation(context)
        val city = locEntry.il
        val reqDistrict = locEntry.ilce
        var ilceDisplay = locEntry.displayName()
        var shortDisplay = locEntry.shortName()

        var mainIcon = "⛅"; var hadiseKod = ""; var tempDouble = Double.NaN
        var descText = "Veri alınamadı"; var nemInt = -1; var ruzgarDouble = Double.NaN
        var ruzgarYon = ""; var ruzgarArrow = ""; var basincDouble = Double.NaN
        var lat = 38.7507; var lon = 30.5567

        val calNow = Calendar.getInstance()
        val hourOfDay = calNow.get(Calendar.HOUR_OF_DAY)
        val isNight = hourOfDay < 6 || hourOfDay >= 19

        val dayFmt = SimpleDateFormat("EEE", trLocale)
        val dailyList = mutableListOf<DayForecast>()
        for (i in 0 until 5) {
            val c = (calNow.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, i) }
            dailyList.add(DayForecast(dayFmt.format(c.time).replaceFirstChar { it.uppercase(trLocale) }, "⛅", -99, -99))
        }
        val hourlyList = mutableListOf<HourSlot>()
        var warningInfo: MgmWarningInfo? = null

        try {
            val merkezUrl = if (reqDistrict.isNotBlank() && !reqDistrict.equals("Merkez", true)) {
                "https://servis.mgm.gov.tr/web/merkezler?il=${Uri.encode(city)}&ilce=${Uri.encode(reqDistrict)}"
            } else "https://servis.mgm.gov.tr/web/merkezler?il=${Uri.encode(city)}"
            var merkezArr = JSONArray(fetchMgmJson(merkezUrl))
            if (merkezArr.length() == 0) merkezArr = JSONArray(fetchMgmJson("https://servis.mgm.gov.tr/web/merkezler?il=${Uri.encode(city)}"))

            if (merkezArr.length() > 0) {
                val merkez = merkezArr.getJSONObject(0)
                val merkezId = merkez.getInt("merkezId")
                val gunlukIstNo = merkez.optInt("gunlukTahminIstNo", merkezId)
                val saatlikIstNo = merkez.optInt("saatlikTahminIstNo", gunlukIstNo)
                val ilce = merkez.optString("ilce", "Merkez")
                val il = merkez.optString("il", city)
                lat = merkez.optDouble("enlem", lat); lon = merkez.optDouble("boylam", lon)
                ilceDisplay = if (ilce.equals(il, true) || ilce.isBlank()) "Merkez, $il" else "$ilce, $il"
                shortDisplay = if (ilce.equals(il, true) || ilce.isBlank() || ilce.equals("Merkez", true)) il else ilce

                val sonArr = JSONArray(fetchMgmJson("https://servis.mgm.gov.tr/web/sondurumlar?merkezid=$merkezId"))
                if (sonArr.length() > 0) {
                    val son = sonArr.getJSONObject(0)
                    tempDouble = son.optDouble("sicaklik", Double.NaN)
                    nemInt = son.optInt("nem", -1)
                    ruzgarDouble = son.optDouble("ruzgarHiz", Double.NaN)
                    val (dTxt, dArr) = decodeWindDir(son.optInt("ruzgarYon", -1))
                    ruzgarYon = dTxt; ruzgarArrow = dArr
                    basincDouble = son.optDouble("denizeIndirgenmisBasinc", Double.NaN)
                    if (basincDouble.isNaN() || basincDouble < 800) basincDouble = son.optDouble("aktuelBasinc", Double.NaN)
                    hadiseKod = son.optString("hadiseKodu", "")
                    val (ic, tx) = decodeHadise(hadiseKod, isNight)
                    mainIcon = ic; descText = tx
                }

                val tahminArr = JSONArray(fetchMgmJson("https://servis.mgm.gov.tr/web/tahminler/gunluk?istno=$gunlukIstNo"))
                if (tahminArr.length() > 0) {
                    val t = tahminArr.getJSONObject(0)
                    for (i in 0 until 5) {
                        val g = i + 1
                        dailyList[i] = dailyList[i].copy(
                            icon = decodeHadise(t.optString("hadiseGun$g", ""), false).first,
                            minTemp = t.optInt("enDusukGun$g", -99),
                            maxTemp = t.optInt("enYuksekGun$g", -99)
                        )
                    }
                }

                try {
                    val saatArr = JSONArray(fetchMgmJson("https://servis.mgm.gov.tr/web/tahminler/saatlik?istno=$saatlikIstNo"))
                    val tahArr = if (saatArr.length() > 0) saatArr.getJSONObject(0).optJSONArray("tahmin") else null
                    if (tahArr != null) {
                        val isoParser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                        val localHourFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
                        val hourOnlyFmt = SimpleDateFormat("H", Locale.US)
                        for (i in 0 until minOf(6, tahArr.length())) {
                            val item = tahArr.getJSONObject(i)
                            var slotNight = false
                            val timeStr = try {
                                val parsed = isoParser.parse(item.optString("tarih", "").substringBefore("."))
                                if (parsed != null) {
                                    val hNum = hourOnlyFmt.format(parsed).toIntOrNull() ?: 12
                                    slotNight = hNum < 6 || hNum >= 19
                                    localHourFmt.format(parsed)
                                } else "--:00"
                            } catch (_: Exception) { "--:00" }
                            val sTemp = item.optDouble("sicaklik", Double.NaN)
                            hourlyList.add(HourSlot(timeStr, decodeHadise(item.optString("hadise", ""), slotNight).first, if (!sTemp.isNaN()) "${sTemp.roundToInt()}°" else "--°", sTemp))
                        }
                    }
                } catch (_: Exception) {}

                warningInfo = fetchCityWarning(city, trLocale)
                if (warningInfo != null && MgmStorage.isWarnNotifEnabled(context)) {
                    val sig = "${city}_${warningInfo.level}_${warningInfo.text}"
                    if (MgmStorage.getLastWarnSignature(context) != sig) {
                        MgmStorage.setLastWarnSignature(context, sig)
                        sendNotification(2002, "mgm_uyari_kanal", "MGM Uyarıları", "⚠ $city • ${warningInfo.level} Uyarı", warningInfo.text, true)
                    }
                }
            }
        } catch (_: Exception) { descText = "Bağlantı hatası" }

        if (hourlyList.size < 6) {
            hourlyList.clear()
            val baseT = if (!tempDouble.isNaN()) tempDouble else 0.0
            for (i in 0 until 6) {
                val h = (hourOfDay + i + 1) % 24
                hourlyList.add(HourSlot(String.format(Locale.US, "%02d:00", h), if (h in 6..18) mainIcon else "🌙", if (!tempDouble.isNaN()) "${baseT.roundToInt()}°" else "--°", baseT))
            }
        }

        val sunTimes = SunCalculator.calculate(lat, lon)
        val moon = MoonCalculator.calculate()
        val feelsLike = calculateFeelsLike(tempDouble, ruzgarDouble, nemInt)
        val feelsStr = if (!feelsLike.isNaN()) "${feelsLike.roundToInt()}°" else "--°"
        val tipText = buildPracticalTip(hadiseKod, tempDouble, feelsLike, ruzgarDouble)
        val yesterdayCompare = MgmStorage.saveTodayTempAndCompare(context, ilceDisplay, tempDouble)

        if (MgmStorage.isCustomAlarmEnabled(context) && !tempDouble.isNaN()) {
            val rainSoon = hourlyList.take(3).any { it.icon in setOf("🌧️", "🌦️", "⛈️", "❄️", "🌨️") }
            val alarmMsg = when {
                tempDouble <= 0.0 -> "$shortDisplay sıcaklığı ${String.format(trLocale, "%.1f°", tempDouble)} — Don riski!"
                rainSoon -> "$shortDisplay için önümüzdeki saatlerde yağış/kar bekleniyor."
                else -> ""
            }
            if (alarmMsg.isNotEmpty()) {
                val sig = "${shortDisplay}_${SimpleDateFormat("yyyy-MM-dd-HH", Locale.US).format(Date())}_$alarmMsg"
                if (MgmStorage.getLastAlarmSignature(context) != sig) {
                    MgmStorage.setLastAlarmSignature(context, sig)
                    sendNotification(2003, "mgm_alarm_kanal", "Özel Hava Alarmı", "🔔 Hava Alarmı • $shortDisplay", alarmMsg, true)
                }
            }
        }

        if (inputData.getBoolean("morning_summary", false) && MgmStorage.isMorningSummaryEnabled(context)) {
            val d0 = dailyList[0]
            val rangeTxt = if (d0.minTemp != -99 && d0.maxTemp != -99) "En düşük ${d0.minTemp}°, en yüksek ${d0.maxTemp}°" else ""
            sendNotification(2004, "mgm_sabah_kanal", "Sabah Özeti", "☀️ Günaydın • $shortDisplay", "$descText ($rangeTxt). $tipText", false)
        }

        updateStatusBarNotification(shortDisplay, mainIcon, tempDouble, descText, feelsStr, dailyList, hourlyList)

        val opacityPct = MgmStorage.getOpacityPercent(context)
        val alpha255 = (opacityPct * 255 / 100).coerceIn(0, 255)
        val dynamicEnabled = MgmStorage.isDynamicBgEnabled(context)
        val dynamicBgRes = pickDynamicBg(hadiseKod, isNight)
        val fScale = MgmStorage.getFontMultiplier(context)
        val iScale = MgmStorage.getIconMultiplier(context)
        val refMin = MgmStorage.getRefreshMinutes(context)
        val nowTime = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        val fullDateStr = SimpleDateFormat("d MMMM EEEE", trLocale).format(Date()).split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase(trLocale) } }

        val tempIntStr = if (!tempDouble.isNaN()) "${tempDouble.roundToInt()}°" else "--°"
        val tempCommaStr = if (!tempDouble.isNaN()) String.format(trLocale, "%.1f°", tempDouble) else "--,-°"
        val tempDotStr = if (!tempDouble.isNaN()) String.format(Locale.US, "%.1f°", tempDouble) else "--°"
        val nemStr = if (nemInt >= 0) "%$nemInt" else "--%"
        val ruzgarStr = if (!ruzgarDouble.isNaN()) String.format(Locale.US, "%.0f km/sa", ruzgarDouble) else "-- km/sa"
        val ruzgarWithDir = if (ruzgarYon.isNotBlank()) "$ruzgarArrow$ruzgarYon $ruzgarStr" else ruzgarStr
        val basincStr = if (!basincDouble.isNaN() && basincDouble > 700) "${basincDouble.roundToInt()} hPa" else "-- hPa"
        val todayMinMax = if (dailyList[0].maxTemp != -99 && dailyList[0].minTemp != -99) "${dailyList[0].maxTemp}°/${dailyList[0].minTemp}°" else "--°/--°"
        val tipCombined = if (yesterdayCompare.isNotEmpty()) "$tipText • $yesterdayCompare" else tipText

        val manager = AppWidgetManager.getInstance(context)
        val openPending = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun act(cls: Class<*>, action: String, code: Int) = PendingIntent.getBroadcast(context, code, Intent(context, cls).apply { this.action = action }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun applyWarn(v: RemoteViews, id: Int) {
            if (warningInfo != null) { v.setViewVisibility(id, View.VISIBLE); v.setTextViewText(id, "⚠ ${warningInfo.level} Uyarı: ${warningInfo.text}"); v.setInt(id, "setBackgroundResource", warningInfo.bgRes) }
            else v.setViewVisibility(id, View.GONE)
        }

        // 1) SAAT + 5 GÜNLÜK + AY GÖRÜNÜMÜ
        val saat5Views = RemoteViews(context.packageName, R.layout.widget_mgm_saat5gun).apply {
            setImageViewResource(R.id.s5_bg_img, if (dynamicEnabled) dynamicBgRes else R.drawable.widget_bg_translucent)
            setInt(R.id.s5_bg_img, "setImageAlpha", alpha255)
            applyWarn(this, R.id.s5_warning)
            setTextViewText(R.id.s5_date, fullDateStr)
            setTextViewText(R.id.s5_city, ilceDisplay)
            setTextViewText(R.id.s5_btn_refresh, "$nowTime ↻")
            setTextViewText(R.id.s5_icon_main, mainIcon)
            setTextViewText(R.id.s5_temp_main, tempCommaStr)
            setTextViewTextSize(R.id.s5_temp_main, TypedValue.COMPLEX_UNIT_SP, 24f * fScale)
            setTextViewTextSize(R.id.s5_clock, TypedValue.COMPLEX_UNIT_SP, 27f * fScale)
            setTextViewTextSize(R.id.s5_date, TypedValue.COMPLEX_UNIT_SP, 10f * fScale)
            setTextViewTextSize(R.id.s5_city, TypedValue.COMPLEX_UNIT_SP, 10f * fScale)
            setTextViewTextSize(R.id.s5_icon_main, TypedValue.COMPLEX_UNIT_SP, 21f * iScale)
            setTextViewTextSize(R.id.s5_summary_line, TypedValue.COMPLEX_UNIT_SP, 9.5f * fScale)
            setTextViewTextSize(R.id.s5_moon_text, TypedValue.COMPLEX_UNIT_SP, 9f * fScale)
            setTextViewText(R.id.s5_summary_line, "$descText, Rüzgar: $ruzgarWithDir  Nem: $nemStr")
            setTextViewText(R.id.s5_moon_emoji, moon.emoji)
            setTextViewText(R.id.s5_moon_text, "Ay: ${moon.phaseName} (%${moon.illuminationPercent}) • Dolunay: ${moon.nextFullMoonDate}")
            val dIds = intArrayOf(R.id.f5_day_0, R.id.f5_day_1, R.id.f5_day_2, R.id.f5_day_3, R.id.f5_day_4)
            val iIds = intArrayOf(R.id.f5_icon_0, R.id.f5_icon_1, R.id.f5_icon_2, R.id.f5_icon_3, R.id.f5_icon_4)
            val tIds = intArrayOf(R.id.f5_temp_0, R.id.f5_temp_1, R.id.f5_temp_2, R.id.f5_temp_3, R.id.f5_temp_4)
            for (i in 0 until 5) {
                val f = dailyList[i]; setTextViewText(dIds[i], f.dayShort); setTextViewText(iIds[i], f.icon)
                setTextViewText(tIds[i], if (f.minTemp != -99 && f.maxTemp != -99) "${f.minTemp}° ${f.maxTemp}°" else "--° --°")
            }
            setOnClickPendingIntent(R.id.s5_open_app, openPending); setOnClickPendingIntent(R.id.s5_weather_click, openPending)
            setOnClickPendingIntent(R.id.s5_btn_refresh, act(MgmSaat5GunWidget::class.java, "ACTION_REFRESH_MGM", 12))
            setOnClickPendingIntent(R.id.s5_btn_prev, act(MgmSaat5GunWidget::class.java, "ACTION_PREV_CITY", 121))
            setOnClickPendingIntent(R.id.s5_btn_next, act(MgmSaat5GunWidget::class.java, "ACTION_NEXT_CITY", 122))
        }
        manager.updateAppWidget(ComponentName(context, MgmSaat5GunWidget::class.java), saat5Views)

        // 2) SAATLİK + GRAFİK
        val saatlikViews = RemoteViews(context.packageName, R.layout.widget_mgm_saatlik).apply {
            setImageViewResource(R.id.s_bg_img, if (dynamicEnabled) dynamicBgRes else R.drawable.widget_bg_sunny)
            setInt(R.id.s_bg_img, "setImageAlpha", alpha255)
            applyWarn(this, R.id.s_warning)
            setTextViewText(R.id.s_icon_main, mainIcon); setTextViewText(R.id.s_temp_main, tempIntStr)
            setTextViewTextSize(R.id.s_temp_main, TypedValue.COMPLEX_UNIT_SP, 27f * fScale)
            setTextViewTextSize(R.id.s_icon_main, TypedValue.COMPLEX_UNIT_SP, 25f * iScale)
            setTextViewTextSize(R.id.s_desc, TypedValue.COMPLEX_UNIT_SP, 11f * fScale)
            setTextViewTextSize(R.id.s_city, TypedValue.COMPLEX_UNIT_SP, 10f * fScale)
            setTextViewText(R.id.s_desc, descText); setTextViewText(R.id.s_minmax, "$todayMinMax • Hiss. $feelsStr")
            setTextViewText(R.id.s_city, shortDisplay); setTextViewText(R.id.s_btn_refresh, "$nowTime ↻")
            setTextViewText(R.id.s_tip, tipCombined); setImageViewBitmap(R.id.s_chart_img, drawHourlyChartBitmap(hourlyList.map { it.tempVal }))
            val tIds = intArrayOf(R.id.h_temp_0, R.id.h_temp_1, R.id.h_temp_2, R.id.h_temp_3, R.id.h_temp_4, R.id.h_temp_5)
            val iIds = intArrayOf(R.id.h_icon_0, R.id.h_icon_1, R.id.h_icon_2, R.id.h_icon_3, R.id.h_icon_4, R.id.h_icon_5)
            val tmIds = intArrayOf(R.id.h_time_0, R.id.h_time_1, R.id.h_time_2, R.id.h_time_3, R.id.h_time_4, R.id.h_time_5)
            for (i in 0 until 6) { setTextViewText(tIds[i], hourlyList[i].tempText); setTextViewText(iIds[i], hourlyList[i].icon); setTextViewText(tmIds[i], hourlyList[i].timeText) }
            setOnClickPendingIntent(R.id.saatlik_root, openPending)
            setOnClickPendingIntent(R.id.s_btn_refresh, act(MgmSaatlikWidget::class.java, "ACTION_REFRESH_MGM", 11))
            setOnClickPendingIntent(R.id.s_btn_prev, act(MgmSaatlikWidget::class.java, "ACTION_PREV_CITY", 111))
            setOnClickPendingIntent(R.id.s_btn_next, act(MgmSaatlikWidget::class.java, "ACTION_NEXT_CITY", 112))
        }
        manager.updateAppWidget(ComponentName(context, MgmSaatlikWidget::class.java), saatlikViews)

        // 3) MODERN KARTLAR
        val modernViews = RemoteViews(context.packageName, R.layout.widget_mgm_modern).apply {
            setImageViewResource(R.id.m_bg_img, if (dynamicEnabled) dynamicBgRes else R.drawable.widget_bg_modern)
            setInt(R.id.m_bg_img, "setImageAlpha", alpha255)
            applyWarn(this, R.id.m_warning)
            setTextViewText(R.id.txt_city, "📍 ${ilceDisplay.uppercase(trLocale)}")
            setTextViewText(R.id.txt_updated, "Güncelleme: $nowTime (${refMin} dk)")
            setTextViewText(R.id.txt_icon_main, mainIcon); setTextViewText(R.id.txt_temp, tempDotStr)
            setTextViewTextSize(R.id.txt_temp, TypedValue.COMPLEX_UNIT_SP, 25f * fScale)
            setTextViewTextSize(R.id.txt_icon_main, TypedValue.COMPLEX_UNIT_SP, 27f * iScale)
            setTextViewTextSize(R.id.txt_city, TypedValue.COMPLEX_UNIT_SP, 10f * fScale)
            setTextViewTextSize(R.id.txt_desc, TypedValue.COMPLEX_UNIT_SP, 10f * fScale)
            setTextViewText(R.id.txt_desc, descText)
            setTextViewText(R.id.m_sun_compact, "🌅 ${sunTimes.sunriseText}\n🌇 ${sunTimes.sunsetText}")
            setTextViewText(R.id.m_feels_tip, "Hiss. $feelsStr • $tipCombined")
            setTextViewText(R.id.txt_humidity, "💧 $nemStr"); setTextViewText(R.id.txt_wind, "💨 $ruzgarWithDir"); setTextViewText(R.id.txt_pressure, "🧭 $basincStr")
            setTextViewText(R.id.txt_d1_name, "Bugün"); setTextViewText(R.id.txt_d1_icon, dailyList[0].icon); setTextViewText(R.id.txt_d1_temp, formatRange(dailyList[0].maxTemp, dailyList[0].minTemp))
            setTextViewText(R.id.txt_d2_name, "Yarın"); setTextViewText(R.id.txt_d2_icon, dailyList[1].icon); setTextViewText(R.id.txt_d2_temp, formatRange(dailyList[1].maxTemp, dailyList[1].minTemp))
            setTextViewText(R.id.txt_d3_name, dailyList[2].dayShort); setTextViewText(R.id.txt_d3_icon, dailyList[2].icon); setTextViewText(R.id.txt_d3_temp, formatRange(dailyList[2].maxTemp, dailyList[2].minTemp))
            setOnClickPendingIntent(R.id.widget_body, openPending)
            setOnClickPendingIntent(R.id.btn_refresh, act(MgmHavaWidget::class.java, "ACTION_REFRESH_MGM", 15))
            setOnClickPendingIntent(R.id.m_btn_prev, act(MgmHavaWidget::class.java, "ACTION_PREV_CITY", 151))
            setOnClickPendingIntent(R.id.m_btn_next, act(MgmHavaWidget::class.java, "ACTION_NEXT_CITY", 152))
        }
        manager.updateAppWidget(ComponentName(context, MgmHavaWidget::class.java), modernViews)

        // 4) AY & GÜNEŞ GECE
        val moonViews = RemoteViews(context.packageName, R.layout.widget_mgm_ayevresi).apply {
            setImageViewResource(R.id.moon_bg_img, R.drawable.widget_bg_night); setInt(R.id.moon_bg_img, "setImageAlpha", alpha255)
            setTextViewText(R.id.moon_city, "🌙 ${shortDisplay.uppercase(trLocale)}"); setTextViewText(R.id.moon_updated, "Güncelleme: $nowTime")
            setTextViewText(R.id.moon_temp_badge, tempDotStr); setTextViewText(R.id.moon_emoji, moon.emoji); setTextViewText(R.id.moon_phase_name, moon.phaseName)
            setTextViewText(R.id.moon_illum, String.format(trLocale, "Aydınlanma: %%%d • Yaş: %.1f gün", moon.illuminationPercent, moon.ageDays))
            setTextViewText(R.id.moon_next_full, "Sonraki Dolunay: ${moon.nextFullMoonDate} (${moon.daysToFullMoon} gün)")
            setTextViewText(R.id.moon_sun_times, "🌅 ${sunTimes.sunriseText}  🌇 ${sunTimes.sunsetText} • ${sunTimes.countdownText}")
            setTextViewText(R.id.moon_weather_desc, "$mainIcon $descText • Hiss. $feelsStr"); setTextViewText(R.id.moon_humidity_wind, "💧 $nemStr  💨 $ruzgarStr")
            setOnClickPendingIntent(R.id.moon_body, openPending)
            setOnClickPendingIntent(R.id.moon_btn_refresh, act(MgmAyEvresiWidget::class.java, "ACTION_REFRESH_MGM", 13))
            setOnClickPendingIntent(R.id.moon_btn_prev, act(MgmAyEvresiWidget::class.java, "ACTION_PREV_CITY", 131))
            setOnClickPendingIntent(R.id.moon_btn_next, act(MgmAyEvresiWidget::class.java, "ACTION_NEXT_CITY", 132))
        }
        manager.updateAppWidget(ComponentName(context, MgmAyEvresiWidget::class.java), moonViews)

        // 5) AYLIK TAKVİM
        val calViews = RemoteViews(context.packageName, R.layout.widget_mgm_takvim).apply {
            setImageViewResource(R.id.cal_bg_img, if (dynamicEnabled) dynamicBgRes else R.drawable.widget_bg_modern); setInt(R.id.cal_bg_img, "setImageAlpha", alpha255)
            setTextViewText(R.id.cal_month_title, SimpleDateFormat("MMMM yyyy", trLocale).format(Date()).uppercase(trLocale))
            setTextViewText(R.id.cal_weather_sub, "$shortDisplay • $tempDotStr • $descText ($nowTime)")
            val todayDom = calNow.get(Calendar.DAY_OF_MONTH)
            val firstCal = (calNow.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
            val daysInMonth = firstCal.getActualMaximum(Calendar.DAY_OF_MONTH)
            val firstDow = (firstCal.get(Calendar.DAY_OF_WEEK) + 5) % 7
            val res = context.resources; val pkg = context.packageName
            for (idx in 0 until 42) {
                val cellId = res.getIdentifier("cal_cell_$idx", "id", pkg)
                val dayId = res.getIdentifier("cal_day_$idx", "id", pkg)
                val icoId = res.getIdentifier("cal_ico_$idx", "id", pkg)
                val dayNum = idx - firstDow + 1
                if (dayNum in 1..daysInMonth) {
                    setTextViewText(dayId, dayNum.toString())
                    val diff = dayNum - todayDom
                    setTextViewText(icoId, if (diff in 0..4) dailyList[diff].icon else "")
                    if (dayNum == todayDom) { setInt(cellId, "setBackgroundResource", R.drawable.cal_today_bg); setTextColor(dayId, Color.parseColor("#0F172A")) }
                    else { setInt(cellId, "setBackgroundResource", R.drawable.cal_cell_transparent); setTextColor(dayId, Color.parseColor(if (idx % 7 >= 5) "#38BDF8" else "#E2E8F0")) }
                } else { setTextViewText(dayId, ""); setTextViewText(icoId, ""); setInt(cellId, "setBackgroundResource", R.drawable.cal_cell_transparent) }
            }
            setOnClickPendingIntent(R.id.cal_header_click, openPending)
            setOnClickPendingIntent(R.id.cal_btn_refresh, act(MgmTakvimWidget::class.java, "ACTION_REFRESH_MGM", 14))
            setOnClickPendingIntent(R.id.cal_btn_prev, act(MgmTakvimWidget::class.java, "ACTION_PREV_CITY", 141))
            setOnClickPendingIntent(R.id.cal_btn_next, act(MgmTakvimWidget::class.java, "ACTION_NEXT_CITY", 142))
        }
        manager.updateAppWidget(ComponentName(context, MgmTakvimWidget::class.java), calViews)

        // 6) İNCE TEK SATIR (4x1)
        val inceViews = RemoteViews(context.packageName, R.layout.widget_mgm_ince).apply {
            setImageViewResource(R.id.ince_bg_img, if (dynamicEnabled) dynamicBgRes else R.drawable.widget_bg_modern); setInt(R.id.ince_bg_img, "setImageAlpha", alpha255)
            setTextViewText(R.id.ince_icon, mainIcon); setTextViewText(R.id.ince_temp, tempIntStr)
            setTextViewTextSize(R.id.ince_temp, TypedValue.COMPLEX_UNIT_SP, 18f * fScale)
            setTextViewTextSize(R.id.ince_icon, TypedValue.COMPLEX_UNIT_SP, 22f * iScale)
            setTextViewTextSize(R.id.ince_city_line, TypedValue.COMPLEX_UNIT_SP, 10f * fScale)
            setTextViewTextSize(R.id.ince_sub_line, TypedValue.COMPLEX_UNIT_SP, 9f * fScale)
            setTextViewText(R.id.ince_city_line, "${if (warningInfo != null) "⚠ " else ""}$shortDisplay • $descText")
            setTextViewText(R.id.ince_sub_line, "Hiss. $feelsStr • 💧 $nemStr • 💨 $ruzgarWithDir • $nowTime")
            setOnClickPendingIntent(R.id.ince_body, openPending)
            setOnClickPendingIntent(R.id.ince_btn_refresh, act(MgmInceWidget::class.java, "ACTION_REFRESH_MGM", 16))
            setOnClickPendingIntent(R.id.ince_btn_prev, act(MgmInceWidget::class.java, "ACTION_PREV_CITY", 161))
            setOnClickPendingIntent(R.id.ince_btn_next, act(MgmInceWidget::class.java, "ACTION_NEXT_CITY", 162))
        }
        manager.updateAppWidget(ComponentName(context, MgmInceWidget::class.java), inceViews)

        // 7) MİNİ KARE TURUNCU (2x2)
        val mkViews = RemoteViews(context.packageName, R.layout.widget_mgm_minikare).apply {
            setImageViewResource(R.id.mk_bg_img, R.drawable.widget_bg_sunset); setInt(R.id.mk_bg_img, "setImageAlpha", alpha255)
            setTextViewText(R.id.mk_city, shortDisplay); setTextViewText(R.id.mk_icon, mainIcon)
            setTextViewText(R.id.mk_temp, tempIntStr); setTextViewTextSize(R.id.mk_temp, TypedValue.COMPLEX_UNIT_SP, 25f * fScale)
            setTextViewText(R.id.mk_sub, "$descText • $todayMinMax")
            setOnClickPendingIntent(R.id.mk_body, openPending)
            setOnClickPendingIntent(R.id.mk_btn_refresh, act(MgmMiniKareWidget::class.java, "ACTION_REFRESH_MGM", 17))
        }
        manager.updateAppWidget(ComponentName(context, MgmMiniKareWidget::class.java), mkViews)

        // 8) NEON SİBER AMOLED (4x2)
        val neonViews = RemoteViews(context.packageName, R.layout.widget_mgm_neon).apply {
            setImageViewResource(R.id.neon_bg_img, R.drawable.widget_bg_neon); setInt(R.id.neon_bg_img, "setImageAlpha", alpha255)
            setTextViewText(R.id.neon_city, "⚡ ${shortDisplay.uppercase(trLocale)}"); setTextViewText(R.id.neon_btn_refresh, "$nowTime ↻")
            setTextViewText(R.id.neon_icon, mainIcon); setTextViewText(R.id.neon_temp, tempDotStr)
            setTextViewTextSize(R.id.neon_temp, TypedValue.COMPLEX_UNIT_SP, 29f * fScale)
            setTextViewText(R.id.neon_desc, "$descText • Hiss. $feelsStr")
            setTextViewText(R.id.neon_metrics, "💧 $nemStr  💨 $ruzgarWithDir")
            setTextViewText(R.id.neon_moon, "${moon.emoji} ${moon.phaseName} (%${moon.illuminationPercent}) • 🌅 ${sunTimes.sunriseText}")
            setOnClickPendingIntent(R.id.neon_body, openPending)
            setOnClickPendingIntent(R.id.neon_btn_refresh, act(MgmNeonWidget::class.java, "ACTION_REFRESH_MGM", 18))
            setOnClickPendingIntent(R.id.neon_btn_prev, act(MgmNeonWidget::class.java, "ACTION_PREV_CITY", 181))
            setOnClickPendingIntent(R.id.neon_btn_next, act(MgmNeonWidget::class.java, "ACTION_NEXT_CITY", 182))
        }
        manager.updateAppWidget(ComponentName(context, MgmNeonWidget::class.java), neonViews)

        // 9) PASTEL AÇIK TEMA (4x2)
        val pasViews = RemoteViews(context.packageName, R.layout.widget_mgm_pastel).apply {
            setImageViewResource(R.id.pas_bg_img, R.drawable.widget_bg_pastel); setInt(R.id.pas_bg_img, "setImageAlpha", alpha255)
            setTextViewText(R.id.pas_icon, mainIcon); setTextViewText(R.id.pas_temp, tempIntStr)
            setTextViewTextSize(R.id.pas_temp, TypedValue.COMPLEX_UNIT_SP, 24f * fScale)
            setTextViewText(R.id.pas_city, shortDisplay); setTextViewText(R.id.pas_desc, "$descText • Hiss. $feelsStr")
            val pIds = intArrayOf(R.id.pas_f1, R.id.pas_f2, R.id.pas_f3, R.id.pas_f4)
            for (i in 0 until 4) {
                val h = hourlyList[i]
                setTextViewText(pIds[i], "${h.timeText}\n${h.icon}\n${h.tempText}")
            }
            setOnClickPendingIntent(R.id.pas_body, openPending)
            setOnClickPendingIntent(R.id.pas_btn_refresh, act(MgmPastelWidget::class.java, "ACTION_REFRESH_MGM", 19))
            setOnClickPendingIntent(R.id.pas_btn_prev, act(MgmPastelWidget::class.java, "ACTION_PREV_CITY", 191))
            setOnClickPendingIntent(R.id.pas_btn_next, act(MgmPastelWidget::class.java, "ACTION_NEXT_CITY", 192))
        }
        manager.updateAppWidget(ComponentName(context, MgmPastelWidget::class.java), pasViews)

        // 10) ZÜMRÜT DOĞA & DETAY (4x2)
        val zumViews = RemoteViews(context.packageName, R.layout.widget_mgm_zumrut).apply {
            setImageViewResource(R.id.zum_bg_img, R.drawable.widget_bg_emerald); setInt(R.id.zum_bg_img, "setImageAlpha", alpha255)
            setTextViewText(R.id.zum_city, "🌿 ${ilceDisplay.uppercase(trLocale)}")
            setTextViewText(R.id.zum_icon, mainIcon); setTextViewText(R.id.zum_temp, tempDotStr)
            setTextViewTextSize(R.id.zum_temp, TypedValue.COMPLEX_UNIT_SP, 25f * fScale)
            setTextViewText(R.id.zum_tip, "$descText • $tipText")
            setTextViewText(R.id.zum_sun, "🌅 ${sunTimes.sunriseText}  🌇 ${sunTimes.sunsetText}  ${moon.emoji} %${moon.illuminationPercent}")
            setTextViewText(R.id.zum_bar, "💧 $nemStr  •  💨 $ruzgarWithDir  •  🧭 $basincStr")
            setOnClickPendingIntent(R.id.zum_body, openPending)
            setOnClickPendingIntent(R.id.zum_btn_refresh, act(MgmZumrutWidget::class.java, "ACTION_REFRESH_MGM", 20))
            setOnClickPendingIntent(R.id.zum_btn_prev, act(MgmZumrutWidget::class.java, "ACTION_PREV_CITY", 201))
            setOnClickPendingIntent(R.id.zum_btn_next, act(MgmZumrutWidget::class.java, "ACTION_NEXT_CITY", 202))
        }
        manager.updateAppWidget(ComponentName(context, MgmZumrutWidget::class.java), zumViews)


        // 11) CAM SAAT + AY GÖRÜNÜMÜ + 5 GÜNLÜK (YENİ TASARIM)
        val moonFullStr = "Ay Görünümü: ${moon.phaseName} (%${moon.illuminationPercent} Aydınlanma) • Sonraki Dolunay: ${moon.nextFullMoonDate}"
        val moonSpan = SpannableString(moonFullStr).apply {
            val phaseStart = moonFullStr.indexOf(moon.phaseName)
            if (phaseStart >= 0) {
                setSpan(ForegroundColorSpan(Color.parseColor("#93C5FD")), phaseStart, phaseStart + moon.phaseName.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val dateStart = moonFullStr.lastIndexOf(moon.nextFullMoonDate)
            if (dateStart >= 0) {
                setSpan(ForegroundColorSpan(Color.parseColor("#93C5FD")), dateStart, dateStart + moon.nextFullMoonDate.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        val csaViews = RemoteViews(context.packageName, R.layout.widget_mgm_camsaatay).apply {
            setImageViewResource(R.id.csa_bg_img, R.drawable.widget_bg_glass_exact)
            setInt(R.id.csa_bg_img, "setImageAlpha", alpha255)
            setTextViewText(R.id.csa_date, fullDateStr)
            setTextViewTextSize(R.id.csa_date, TypedValue.COMPLEX_UNIT_SP, 11f * fScale)
            setTextViewTextSize(R.id.csa_clock, TypedValue.COMPLEX_UNIT_SP, 32f * fScale)
            setTextViewText(R.id.csa_city, ilceDisplay)
            setTextViewTextSize(R.id.csa_city, TypedValue.COMPLEX_UNIT_SP, 12f * fScale)
            setTextViewText(R.id.csa_btn_refresh, "$nowTime ↻")
            setTextViewTextSize(R.id.csa_btn_refresh, TypedValue.COMPLEX_UNIT_SP, 10f * fScale)
            setTextViewText(R.id.csa_icon_main, mainIcon)
            setTextViewTextSize(R.id.csa_icon_main, TypedValue.COMPLEX_UNIT_SP, 24f * iScale)
            setTextViewText(R.id.csa_temp_main, tempCommaStr)
            setTextViewTextSize(R.id.csa_temp_main, TypedValue.COMPLEX_UNIT_SP, 29f * fScale)
            setTextViewText(R.id.csa_summary_line, "$descText, Rüzgar: $ruzgarWithDir  Nem: $nemStr")
            setTextViewTextSize(R.id.csa_summary_line, TypedValue.COMPLEX_UNIT_SP, 10f * fScale)
            setImageViewBitmap(R.id.csa_moon_img, drawMoonPhaseBitmap(moon.ageDays))
            setTextViewText(R.id.csa_moon_text, moonSpan)
            setTextViewTextSize(R.id.csa_moon_text, TypedValue.COMPLEX_UNIT_SP, 9f * fScale)

            val dIds = intArrayOf(R.id.csa_day_0, R.id.csa_day_1, R.id.csa_day_2, R.id.csa_day_3, R.id.csa_day_4)
            val iIds = intArrayOf(R.id.csa_icon_0, R.id.csa_icon_1, R.id.csa_icon_2, R.id.csa_icon_3, R.id.csa_icon_4)
            val tIds = intArrayOf(R.id.csa_temp_0, R.id.csa_temp_1, R.id.csa_temp_2, R.id.csa_temp_3, R.id.csa_temp_4)
            for (i in 0 until 5) {
                val f = dailyList[i]
                setTextViewText(dIds[i], f.dayShort)
                setTextViewTextSize(dIds[i], TypedValue.COMPLEX_UNIT_SP, 11f * fScale)
                setTextViewText(iIds[i], f.icon)
                setTextViewTextSize(iIds[i], TypedValue.COMPLEX_UNIT_SP, 15f * iScale)
                setTextViewText(tIds[i], if (f.minTemp != -99 && f.maxTemp != -99) "${f.minTemp}° ${f.maxTemp}°" else "--° --°")
                setTextViewTextSize(tIds[i], TypedValue.COMPLEX_UNIT_SP, 10f * fScale)
            }
            setOnClickPendingIntent(R.id.csa_open_app, openPending)
            setOnClickPendingIntent(R.id.csa_weather_click, openPending)
            setOnClickPendingIntent(R.id.csa_btn_refresh, act(MgmCamSaatAyWidget::class.java, "ACTION_REFRESH_MGM", 21))
            setOnClickPendingIntent(R.id.csa_btn_prev, act(MgmCamSaatAyWidget::class.java, "ACTION_PREV_CITY", 211))
            setOnClickPendingIntent(R.id.csa_btn_next, act(MgmCamSaatAyWidget::class.java, "ACTION_NEXT_CITY", 212))
        }
        manager.updateAppWidget(ComponentName(context, MgmCamSaatAyWidget::class.java), csaViews)

        return Result.success()
    }


    private fun drawMoonPhaseBitmap(ageDays: Double): Bitmap {
        val size = 96
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = size / 2f
        val cy = size / 2f
        val r = size * 0.44f

        val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2A3441"); style = Paint.Style.FILL }
        val lightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E2E8F0"); style = Paint.Style.FILL }
        val craterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3394A3B8"); style = Paint.Style.FILL }
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#66FFFFFF"); style = Paint.Style.STROKE; strokeWidth = 2f }

        // Base dark moon sphere
        canvas.drawCircle(cx, cy, r, darkPaint)

        // Phase illumination geometry (0..1)
        val synodic = 29.53058867
        val phase = ((ageDays % synodic) + synodic) % synodic / synodic
        val oval = RectF(cx - r, cy - r, cx + r, cy + r)

        if (phase < 0.5) {
            // Waxing: right half illuminated
            canvas.drawArc(oval, -90f, 180f, true, lightPaint)
            val k = kotlin.math.cos(phase * 2.0 * Math.PI).toFloat()
            val rx = kotlin.math.abs(k) * r
            val termRect = RectF(cx - rx, cy - r, cx + rx, cy + r)
            canvas.drawOval(termRect, if (k > 0) darkPaint else lightPaint)
        } else {
            // Waning: left half illuminated
            canvas.drawArc(oval, 90f, 180f, true, lightPaint)
            val k = kotlin.math.cos(phase * 2.0 * Math.PI).toFloat()
            val rx = kotlin.math.abs(k) * r
            val termRect = RectF(cx - rx, cy - r, cx + rx, cy + r)
            canvas.drawOval(termRect, if (k > 0) darkPaint else lightPaint)
        }

        // Subtle craters & soft rim
        canvas.drawCircle(cx + r * 0.28f, cy - r * 0.22f, r * 0.14f, craterPaint)
        canvas.drawCircle(cx - r * 0.20f, cy + r * 0.25f, r * 0.18f, craterPaint)
        canvas.drawCircle(cx + r * 0.15f, cy + r * 0.35f, r * 0.10f, craterPaint)
        canvas.drawCircle(cx, cy, r, rimPaint)
        return bmp
    }

    private fun drawHourlyChartBitmap(temps: List<Double>): Bitmap {
        val w = 600; val h = 76
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val valid = temps.map { if (it.isNaN()) 0.0 else it }
        if (valid.size < 2) return bmp
        val minT = (valid.minOrNull() ?: 0.0) - 1.0; val maxT = (valid.maxOrNull() ?: 1.0) + 1.0
        val span = (maxT - minT).coerceAtLeast(1.0)
        val padX = 50f; val padY = 14f; val stepX = (w - 2 * padX) / (valid.size - 1)
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E0F2FE"); strokeWidth = 4f; style = Paint.Style.STROKE }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FDE047"); style = Paint.Style.FILL }
        val path = Path(); val pts = mutableListOf<Pair<Float, Float>>()
        for (i in valid.indices) {
            val x = padX + i * stepX; val y = (h - padY) - ((valid[i] - minT) / span).toFloat() * (h - 2 * padY)
            pts.add(x to y); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, linePaint); for ((x, y) in pts) canvas.drawCircle(x, y, 7f, dotPaint)
        return bmp
    }

    private fun updateStatusBarNotification(city: String, icon: String, temp: Double, desc: String, feelsStr: String, daily: List<DayForecast>, hourly: List<HourSlot>) {
        val nm = NotificationManagerCompat.from(context)
        if (!MgmStorage.isStatusBarTempEnabled(context)) { nm.cancel(2001); return }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val chId = "mgm_sabit_derece"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(NotificationChannel(chId, "Sabit Hava Durumu", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        }
        val tStr = if (!temp.isNaN()) "${temp.roundToInt()}°" else "--°"
        val hourlySummary = hourly.take(4).joinToString("  ") { "${it.timeText}:${it.tempText}" }
        val dailySummary = daily.joinToString("\n") { "${it.dayShort}: ${it.icon} ${if (it.minTemp != -99 && it.maxTemp != -99) "${it.minTemp}° / ${it.maxTemp}°" else "--°"}" }
        val pending = PendingIntent.getActivity(context, 501, Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notif = NotificationCompat.Builder(context, chId).setSmallIcon(R.drawable.ic_launcher_mgm)
            .setContentTitle("$icon $tStr • $city ($desc)").setContentText("Hiss. $feelsStr • $hourlySummary")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Saatlik: $hourlySummary\n\n5 Günlük:\n$dailySummary"))
            .setOngoing(true).setSilent(true).setContentIntent(pending).build()
        nm.notify(2001, notif)
    }

    private fun sendNotification(id: Int, chId: String, chName: String, title: String, text: String, high: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(NotificationChannel(chId, chName, if (high) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT))
        }
        val pending = PendingIntent.getActivity(context, id, Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notif = NotificationCompat.Builder(context, chId).setSmallIcon(R.drawable.ic_launcher_mgm).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(pending).setAutoCancel(true).build()
        NotificationManagerCompat.from(context).notify(id, notif)
    }

    private fun calculateFeelsLike(t: Double, w: Double, h: Int): Double {
        if (t.isNaN()) return Double.NaN
        if (t <= 10.0 && !w.isNaN() && w > 4.8) { val v = w.pow(0.16); return 13.12 + 0.6215 * t - 11.37 * v + 0.3965 * t * v }
        if (t >= 27.0 && h >= 40) return t + 0.05 * (h - 40) * (t - 20.0) / 10.0
        return t
    }

    private fun buildPracticalTip(code: String, t: Double, f: Double, w: Double): String = when {
        code.uppercase(Locale.US) in setOf("K", "HKY", "YKY", "KKY") -> "Kar yağışı • Kaygan zemin"
        code.uppercase(Locale.US) in setOf("Y", "HY", "KY", "SY", "GSY") -> "Yağış var • Şemsiye al"
        (!t.isNaN() && t <= 0.0) || (!f.isNaN() && f <= 0.0) -> "Don riski • Kalın giyin"
        !w.isNaN() && w >= 35.0 -> "Kuvvetli rüzgar"
        !t.isNaN() && t >= 30.0 -> "Sıcak hava • Bol su iç"
        code.uppercase(Locale.US) in setOf("SIS", "PUS") -> "Sisli • Görüş düşük"
        else -> "Hava sakin ve elverişli"
    }

    private fun pickDynamicBg(code: String, isNight: Boolean): Int {
        if (isNight) return R.drawable.widget_bg_night
        return when (code.uppercase(Locale.US)) {
            "A", "AB" -> R.drawable.widget_bg_sunny
            "K", "HKY", "YKY", "KKY" -> R.drawable.widget_bg_snowy
            "Y", "HY", "KY", "SY", "GSY" -> R.drawable.widget_bg_rainy
            "PB", "CB", "SIS", "PUS" -> R.drawable.widget_bg_cloudy
            else -> R.drawable.widget_bg_modern
        }
    }

    private fun fetchCityWarning(city: String, trLocale: Locale): MgmWarningInfo? = try {
        val arr = JSONArray(fetchMgmJson("https://servis.mgm.gov.tr/web/uyarilar"))
        val cLow = city.lowercase(trLocale)
        var found: MgmWarningInfo? = null
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            if (obj.toString().lowercase(trLocale).contains(cLow)) {
                val baslik = obj.optString("baslik", obj.optString("uyari", "Meteorolojik Uyarı"))
                val renk = obj.optString("renk", obj.optString("seviye", "")).lowercase(trLocale)
                val (lvl, bg) = when {
                    renk.contains("kırmızı") || renk.contains("kirmizi") -> "Kırmızı" to R.drawable.warn_bg_red
                    renk.contains("turuncu") -> "Turuncu" to R.drawable.warn_bg_orange
                    else -> "Sarı" to R.drawable.warn_bg_yellow
                }
                found = MgmWarningInfo(lvl, baslik, bg); break
            }
        }
        found
    } catch (_: Exception) { null }

    private fun formatRange(max: Int, min: Int): String = if (max != -99 && min != -99) "${max}° / ${min}°" else "--° / --°"
    private fun decodeWindDir(deg: Int): Pair<String, String> = if (deg < 0) "" to "" else arrayOf("K" to "↓", "KD" to "↙", "D" to "←", "GD" to "↖", "G" to "↑", "GB" to "↗", "B" to "→", "KB" to "↘")[((deg + 22) % 360) / 45]

    private fun fetchMgmJson(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"; connectTimeout = 10000; readTimeout = 10000
            setRequestProperty("Origin", "https://www.mgm.gov.tr"); setRequestProperty("Referer", "https://www.mgm.gov.tr/"); setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun decodeHadise(code: String, isNight: Boolean): Pair<String, String> = when (code.uppercase(Locale.US)) {
        "A" -> (if (isNight) "🌙" else "☀️") to "Açık"
        "AB" -> (if (isNight) "🌙" else "🌤️") to "Az Bulutlu"
        "PB" -> (if (isNight) "☁️" else "⛅") to "Parçalı Bulutlu"
        "CB" -> "☁️" to "Çok Bulutlu"
        "SIS" -> "🌫️" to "Sisli"
        "PUS" -> "🌫️" to "Puslu"
        "HY" -> "🌦️" to "Hafif Yağmurlu"
        "Y" -> "🌧️" to "Yağmurlu"
        "KY" -> "🌧️" to "Kuvvetli Yağmurlu"
        "KKY" -> "🌨️" to "Karla Karışık Yağmur"
        "HKY" -> "❄️" to "Hafif Kar Yağışlı"
        "K" -> "❄️" to "Kar Yağışlı"
        "YKY" -> "❄️" to "Yoğun Kar Yağışlı"
        "GSY" -> "⛈️" to "Gökgürültülü Sağanak"
        "SY" -> "🌦️" to "Sağanak Yağışlı"
        "R" -> "💨" to "Rüzgarlı"
        else -> (if (isNight) "🌙" else "⛅") to if (code.isBlank()) "MGM Anlık" else "Hava: $code"
    }
}
