package dev.cadence.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The values below are the published sunsets for those places and dates. The tolerance
 * is three minutes, which is inside the minute the day rounds to and far inside the
 * forty-five minute margin the afternoon light keeps before sunset.
 */
class SunTest {

    private fun check(date: String, latitude: Double, longitude: Double, zone: String, expected: String) {
        val got = Sun.sunset(LocalDate.parse(date), latitude, longitude, ZoneId.of(zone))
        assertTrue(got != null, "no sunset for $date at $latitude,$longitude")
        val want = LocalTime.parse(expected)
        val diff = Math.abs(got!!.toSecondOfDay() - want.toSecondOfDay())
        assertTrue(diff <= 3 * 60, "sunset on $date at $latitude,$longitude was $got, expected about $want")
    }

    @Test
    fun `chennai in december sets a little before six`() {
        check("2026-12-23", 13.0827, 80.2707, "Asia/Kolkata", "17:49")
    }

    @Test
    fun `chennai in june sets after six`() {
        check("2026-06-21", 13.0827, 80.2707, "Asia/Kolkata", "18:37")
    }

    @Test
    fun `london in midsummer sets at twenty-one twenty-one`() {
        check("2026-06-21", 51.5072, -0.1276, "Europe/London", "21:21")
    }

    @Test
    fun `london at midwinter sets before four`() {
        check("2026-12-23", 51.5072, -0.1276, "Europe/London", "15:54")
    }

    @Test
    fun `sydney in december sets in the evening`() {
        check("2026-12-23", -33.8688, 151.2093, "Australia/Sydney", "20:06")
    }

    @Test
    fun `a sun that never sets has no sunset`() {
        assertNull(Sun.sunset(LocalDate.parse("2026-06-21"), 64.1466, -21.9426, ZoneId.of("Atlantic/Reykjavik")))
        assertNull(Sun.sunset(LocalDate.parse("2026-12-21"), 78.2232, 15.6469, ZoneId.of("Arctic/Longyearbyen")))
    }

    /**
     * The two days a year when the clock moves, which is the case an offset read at midnight gets
     * wrong: the changeover happens at 01:00 or 02:00, so the offset at the sunset is not the
     * offset at the start of the same date. Both directions are here because they fail opposite
     * ways: an hour early in spring, an hour late in autumn. The times are the published ones.
     */
    @Test
    fun `the sunset on a spring-forward day is in the offset the sunset falls in`() {
        check("2026-03-29", 51.5072, -0.1276, "Europe/London", "19:28")
        check("2026-03-08", 40.7128, -74.0060, "America/New_York", "18:55")
    }

    @Test
    fun `the sunset on a fall-back day is in the offset the sunset falls in`() {
        check("2026-10-25", 51.5072, -0.1276, "Europe/London", "16:46")
        check("2026-11-01", 40.7128, -74.0060, "America/New_York", "16:52")
    }

    @Test
    fun `an impossible fix is refused rather than guessed`() {
        assertNull(Sun.sunset(LocalDate.parse("2026-12-23"), 91.0, 80.0, ZoneId.of("Asia/Kolkata")))
        assertNull(Sun.sunset(LocalDate.parse("2026-12-23"), 13.0, 181.0, ZoneId.of("Asia/Kolkata")))
    }

    @Test
    fun `the same instant in two zones is one sunset`() {
        val kolkata = Sun.sunset(LocalDate.parse("2026-12-23"), 13.0827, 80.2707, ZoneId.of("Asia/Kolkata"))
        val utc = Sun.sunset(LocalDate.parse("2026-12-23"), 13.0827, 80.2707, ZoneId.of("UTC"))
        assertEquals(kolkata!!.toSecondOfDay() - 5 * 3600 - 1800, utc!!.toSecondOfDay())
    }
}
