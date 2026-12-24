package dev.cadence.app

import android.Manifest
import android.location.Location
import android.location.LocationManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowApplication
import java.time.LocalDate

/**
 * What the store writes down. The privacy sentence next to the location button is only
 * true if no coordinate ever reaches the preferences, so that is what this checks.
 */
@RunWith(RobolectricTestRunner::class)
class StoreTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    // The fix in this class is in Chennai and the number the store keeps is the wall clock the
    // screen prints, so the device zone is pinned to the fix's zone for the length of a test.
    // Unpinned, the calculation runs in whatever zone the machine has: on a UTC runner the same
    // Chennai fix works out 12:19 and the 17:49 assertion fails, which is how CI first caught it,
    // and it means this test had only ever passed on a machine set to IST.
    private var zoneBefore: java.util.TimeZone? = null

    @Before
    fun pinTheDeviceZone() {
        zoneBefore = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Kolkata"))
    }

    @After
    fun restoreTheDeviceZone() {
        zoneBefore?.let { java.util.TimeZone.setDefault(it) }
    }

    @Test
    fun `a location fix leaves a sunset time and no coordinates behind`() {
        val store = Store(context)
        // What MainActivity does after the fix: compute the sunset, keep the minute.
        store.setSunset("2026-12-23", 17 * 60 + 49)

        assertEquals(17 * 60 + 49, store.sunsetOn("2026-12-23"))
        assertNull("another day has no sunset", store.sunsetOn("2026-12-24"))

        val keys = context.getSharedPreferences("cadence", android.content.Context.MODE_PRIVATE)
            .all.keys
        val coordinateKeys = keys.filter { key ->
            val k = key.lowercase()
            k.contains("lat") || k.contains("lon") || k.contains("place") || k.contains("location") ||
                k.contains("coord") || k.contains("fix")
        }
        assertEquals(
            "the store holds something that could be a location: $coordinateKeys (all keys: $keys)",
            emptyList<String>(),
            coordinateKeys
        )
        assertFalse("a coordinate value survived in the store: ${keys}", keys.any { it.startsWith("sunset") && it.endsWith("lat") })
    }

    @Test
    fun `forgetting the sunset removes it`() {
        val store = Store(context)
        store.setSunset("2026-12-23", 17 * 60 + 49)
        store.forgetSunset("2026-12-23")
        assertNull(store.sunsetOn("2026-12-23"))
    }
    @Test
    fun `a launch with a known fix works out the sunset without anyone tapping the button`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        ShadowApplication::class.java.cast(shadowOf(app))
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)

        val manager = app.getSystemService(android.content.Context.LOCATION_SERVICE) as LocationManager
        val chennai = Location(LocationManager.NETWORK_PROVIDER).apply {
            latitude = 13.0827
            longitude = 80.2707
            accuracy = 100f
            time = System.currentTimeMillis()
        }
        shadowOf(manager).setLastKnownLocation(LocationManager.NETWORK_PROVIDER, chennai)

        val store = Store(app)
        val date = LocalDate.parse("2026-12-23")
        assertNull("the store already had a sunset", store.sunsetOn(date.toString()))

        // This is what the app does at launch now, with no tap anywhere.
        val sunset = Sunset.forToday(store, app, date)

        assertTrue("no sunset was worked out from the fix", sunset != null)
        // Chennai on 23 December sets at about 17:49; three minutes is the tolerance the
        // solar tests use, so it is the tolerance here too.
        val stored = store.sunsetOn(date.toString())
        assertTrue(
            "the stored sunset is $stored, not within three minutes of 17:49",
            Math.abs(stored!! - (17 * 60 + 49)) <= 3
        )
        assertTrue(
            "the worked-out sunset is not the one stored",
            sunset!!.hour * 60 + sunset.minute == store.sunsetOn(date.toString())
        )
        val keys = app.getSharedPreferences("cadence", android.content.Context.MODE_PRIVATE).all.keys
        assertTrue(
            "a coordinate reached the store: $keys",
            keys.none { it.lowercase().let { k -> k.contains("lat") || k.contains("lon") || k.contains("place") } }
        )
    }

    @Test
    fun `with no permission nothing is worked out and nothing is stored`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val store = Store(app)
        val date = LocalDate.parse("2026-12-23")
        assertNull(Sunset.forToday(store, app, date))
        assertNull(store.sunsetOn(date.toString()))
    }

}
