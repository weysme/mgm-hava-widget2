package com.example.mgmhava

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

data class MoonInfo(
    val emoji: String,
    val phaseName: String,
    val illuminationPercent: Int,
    val ageDays: Double,
    val daysToFullMoon: Int,
    val nextFullMoonDate: String
)

object MoonCalculator {
    private const val SYNODIC_MONTH = 29.53058867
    private const val KNOWN_NEW_MOON_MS = 947182440000L

    fun calculate(nowMillis: Long = System.currentTimeMillis()): MoonInfo {
        val daysSince = (nowMillis - KNOWN_NEW_MOON_MS) / 86400000.0
        var age = daysSince % SYNODIC_MONTH
        if (age < 0) age += SYNODIC_MONTH
        val phase = age / SYNODIC_MONTH
        val illumination = ((1.0 - cos(2.0 * PI * phase)) / 2.0 * 100.0).roundToInt()

        val fullMoonAge = SYNODIC_MONTH / 2.0
        val diffFull = if (age <= fullMoonAge) fullMoonAge - age else (SYNODIC_MONTH - age) + fullMoonAge
        val daysToFull = diffFull.roundToInt()

        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, daysToFull) }
        val nextFullDate = SimpleDateFormat("d MMMM", Locale("tr", "TR")).format(cal.time)

        val (emoji, name) = when {
            age < 1.845 -> "🌑" to "Yeni Ay"
            age < 5.536 -> "🌒" to "Hilal (Büyüyen)"
            age < 9.228 -> "🌓" to "İlk Dördün"
            age < 12.919 -> "🌔" to "Şişkin Ay"
            age < 16.610 -> "🌕" to "Dolunay"
            age < 20.302 -> "🌖" to "Şişkin Ay (Küçülen)"
            age < 23.993 -> "🌗" to "Son Dördün"
            age < 27.684 -> "🌘" to "Hilal (Küçülen)"
            else -> "🌑" to "Yeni Ay"
        }
        return MoonInfo(emoji, name, illumination, age, daysToFull, nextFullDate)
    }
}
