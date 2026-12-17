package com.example.mgmhava

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

data class SunTimes(val sunriseText: String, val sunsetText: String, val countdownText: String)

object SunCalculator {
    fun calculate(lat: Double, lon: Double): SunTimes {
        val cal = Calendar.getInstance()
        val tzOffsetHours = TimeZone.getDefault().getOffset(cal.timeInMillis) / 3600000.0
        val dayOfYear = cal.get(Calendar.DAY_OF_YEAR)
        val sr = computeSunEvent(dayOfYear, lat, lon, tzOffsetHours, true)
        val ss = computeSunEvent(dayOfYear, lat, lon, tzOffsetHours, false)
        if (sr.isNaN() || ss.isNaN()) return SunTimes("--:--", "--:--", "")
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val srMin = (sr * 60).toInt().coerceIn(0, 1439)
        val ssMin = (ss * 60).toInt().coerceIn(0, 1439)
        val cd = when {
            nowMin < srMin -> "Gün doğumuna ${formatDiff(srMin - nowMin)}"
            nowMin < ssMin -> "Gün batımına ${formatDiff(ssMin - nowMin)}"
            else -> "Gün doğumuna ${formatDiff((1440 - nowMin) + srMin)}"
        }
        return SunTimes(formatMinutes(srMin), formatMinutes(ssMin), cd)
    }

    private fun computeSunEvent(n: Int, lat: Double, lon: Double, tzOffset: Double, isSunrise: Boolean): Double {
        val d2r = Math.PI / 180.0; val r2d = 180.0 / Math.PI
        val lngHour = lon / 15.0
        val t = if (isSunrise) n + ((6.0 - lngHour) / 24.0) else n + ((18.0 - lngHour) / 24.0)
        val m = (0.9856 * t) - 3.289
        var l = (m + (1.916 * sin(m * d2r)) + (0.020 * sin(2 * m * d2r)) + 282.634) % 360.0
        if (l < 0) l += 360.0
        var ra = (r2d * kotlin.math.atan(0.91764 * tan(l * d2r))) % 360.0
        if (ra < 0) ra += 360.0
        ra = (ra + (floor(l / 90.0) * 90.0 - floor(ra / 90.0) * 90.0)) / 15.0
        val sinDec = 0.39782 * sin(l * d2r)
        val cosDec = cos(asin(sinDec))
        val cosH = (cos(90.833 * d2r) - (sinDec * sin(lat * d2r))) / (cosDec * cos(lat * d2r))
        if (cosH > 1.0 || cosH < -1.0) return Double.NaN
        val h = if (isSunrise) (360.0 - r2d * acos(cosH)) / 15.0 else (r2d * acos(cosH)) / 15.0
        var ut = (h + ra - (0.06571 * t) - 6.622 - lngHour) % 24.0
        if (ut < 0) ut += 24.0
        return ((ut + tzOffset) % 24.0 + 24.0) % 24.0
    }

    private fun formatMinutes(m: Int): String = String.format(Locale.US, "%02d:%02d", m / 60, m % 60)
    private fun formatDiff(m: Int): String = if (m / 60 > 0) "${m / 60} sa ${m % 60} dk" else "${m % 60} dk"
}
