package mx.velora.android.detail

/**
 * Altitud de una grabación del reloj (ADR-032) lista para graficar con su propio eje: km y tiempo desde que el reloj
 * empezó a grabar. Como `watchAltitudeSeries` de la web (`velora-web/src/lib/activities/secondary.ts`). null si no hay
 * altitud o no hay con qué ubicarla en el eje.
 */
fun watchAltitudeSeries(streams: Map<String, List<Double?>>, sampleCount: Int): PreparedSeries? {
    val prepared = prepareSeries(streams.filterKeys { it in WATCH_STREAMS }, sampleCount)
    val altitude = prepared.copy(series = prepared.series.filter { it.key == ChartSeriesKey.ALTITUDE }, positions = null)
    return altitude.takeUnless { it.isEmpty }
}

private val WATCH_STREAMS = setOf("TIME", "DISTANCE", "ALTITUDE")
