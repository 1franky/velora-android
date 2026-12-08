package mx.velora.android

import mx.velora.android.detail.ChartSeriesKey
import mx.velora.android.detail.watchAltitudeSeries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchSeriesTest {

    @Test
    fun keepsOnlyTheAltitudeWithItsAxesAndNoPosition() {
        val prepared = watchAltitudeSeries(
            mapOf(
                "TIME" to listOf(0.0, 10_000.0, 20_000.0),
                "DISTANCE" to listOf(0.0, 50.0, 100.0),
                "ALTITUDE" to listOf(2240.0, 2245.0, 2250.0),
                "HEART_RATE" to listOf(120.0, 130.0, 140.0),
                "LATITUDE" to listOf(19.3, 19.4, 19.5),
                "LONGITUDE" to listOf(-99.2, -99.1, -99.0),
            ),
            sampleCount = 3,
        )!!

        assertEquals(listOf(ChartSeriesKey.ALTITUDE), prepared.series.map { it.key })
        assertEquals(2240.0, prepared.series.single().min, 0.0)
        assertEquals(2250.0, prepared.series.single().max, 0.0)
        assertEquals(listOf(0.0, 0.05, 0.1), prepared.distanceKm)
        assertEquals(listOf(0.0, 10.0, 20.0), prepared.elapsedSeconds)
        assertNull(prepared.positions)
    }

    @Test
    fun withoutAltitudeOrAxisThereIsNoChart() {
        assertNull(watchAltitudeSeries(mapOf("TIME" to listOf(0.0, 1000.0), "ALTITUDE" to listOf(null, null)), 2))
        assertNull(watchAltitudeSeries(mapOf("ALTITUDE" to listOf(2240.0, 2241.0)), 2))
    }
}
