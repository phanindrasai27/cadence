package dev.cadence.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.tan
import kotlin.math.PI

/**
 * Sunset from where he actually is, not from a table of months. The day clamps its
 * afternoon light to this, so a wrong sunset moves a real prompt.
 *
 * NOAA's approximation: fractional year, equation of time, solar declination, hour
 * angle at 90.833 degrees (the sun's upper limb plus refraction). Accurate to a
 * couple of minutes between the tropics and the mid latitudes, which is all the
 * day needs.
 */
object Sun {

    /** Local sunset, or null when the sun does not set that day or the fix is unusable. */
    fun sunset(date: LocalDate, latitude: Double, longitude: Double, zone: ZoneId): LocalTime? {
        if (latitude !in -89.0..89.0 || longitude !in -180.0..180.0) return null
        val minutes = sunsetUtcMinutes(date, latitude, longitude) ?: return null
        // The offset at the sunset itself, not at the start of the date. On a changeover day the
        // clock moves between midnight and the evening, so an offset read at midnight puts the
        // sunset an hour early in spring and an hour late in autumn: the two days a year the
        // afternoon light's forty-five minute clamp is an hour out, and on the autumn day it can
        // hold a window open past a sun that has already set.
        val atSunset = date.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds((minutes * 60).roundToLong())
        val offset = zone.rules.getOffset(atSunset).totalSeconds / 60.0
        val local = minutes + offset
        if (local < 0 || local >= 24 * 60) return null
        val whole = local.toInt()
        return LocalTime.of(whole / 60, whole % 60)
    }

    /** Sunset in minutes after UTC midnight, or null when the sun stays up or stays down. */
    fun sunsetUtcMinutes(date: LocalDate, latitude: Double, longitude: Double): Double? {
        val g = 2 * PI / 365.0 * (date.dayOfYear - 1 + 0.5)
        val eqTime = 229.18 * (
            0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) -
                0.014615 * cos(2 * g) - 0.040849 * sin(2 * g)
            )
        val decl = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) -
            0.006758 * cos(2 * g) + 0.000907 * sin(2 * g) -
            0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
        val lat = Math.toRadians(latitude)
        val cosHourAngle = cos(Math.toRadians(90.833)) / (cos(lat) * cos(decl)) - tan(lat) * tan(decl)
        if (cosHourAngle < -1.0 || cosHourAngle > 1.0) return null
        val hourAngle = Math.toDegrees(acos(cosHourAngle))
        return 720.0 - 4.0 * (longitude - hourAngle) - eqTime
    }
}
