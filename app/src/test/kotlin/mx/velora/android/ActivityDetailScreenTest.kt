package mx.velora.android

import androidx.compose.material3.Text
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mx.velora.android.core.data.ActivityDetailRepository
import mx.velora.android.core.designsystem.VeloraTheme
import mx.velora.android.core.network.VeloraApi
import mx.velora.android.core.session.SessionManager
import mx.velora.android.core.session.SessionStore
import mx.velora.android.core.session.StoredSession
import mx.velora.android.detail.ActivityDetailScreen
import mx.velora.android.detail.ActivityDetailViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "es-rMX-w411dp-h2400dp")
class ActivityDetailScreenTest {

    @get:Rule val compose = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val id = "6f1c3c62-5a0e-4a4e-9a51-0b2c8f8d2f10"
    private val requests = CopyOnWriteArrayList<String>()
    @Volatile private var detailStatus = HttpStatusCode.OK
    @Volatile private var offline = false
    @Volatile private var lapsFail = false
    @Volatile private var trackHidden = false
    @Volatile private var detail = DETAIL
    @Volatile private var watch = WATCH

    private val engine = MockEngine { request ->
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val path = request.url.encodedPath
        if (path == "/api/v1/auth/refresh") return@MockEngine respond(TOKENS, HttpStatusCode.OK, json)
        if (offline) throw IOException("sin red")
        requests += path + "?" + request.url.encodedQuery
        when {
            path.endsWith("/secondary-recordings") -> respond(watch, HttpStatusCode.OK, json)
            path.startsWith("/api/v1/secondary-recordings/") && path.endsWith("/streams") -> respond(WATCH_STREAMS, HttpStatusCode.OK, json)
            path.endsWith("/streams") -> respond(STREAMS, HttpStatusCode.OK, json)
            path.endsWith("/laps") ->
                if (lapsFail) respond("""{"status":500,"title":"x"}""", HttpStatusCode.InternalServerError, json) else respond(LAPS, HttpStatusCode.OK, json)
            path.endsWith("/climbs") -> respond(CLIMBS, HttpStatusCode.OK, json)
            path.endsWith("/track") ->
                if (trackHidden) {
                    respond("""{"status":404,"title":"Oculto"}""", HttpStatusCode.NotFound, json)
                } else {
                    respond(TRACK, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/geo+json"))
                }
            detailStatus != HttpStatusCode.OK -> respond("""{"status":404,"title":"No encontrada"}""", detailStatus, json)
            else -> respond(detail, HttpStatusCode.OK, json)
        }
    }

    private val repository = ActivityDetailRepository(
        SessionManager(
            store = object : SessionStore {
                var saved: StoredSession? = StoredSession("http://servidor", "propietario@example.com", "r0")
                override suspend fun read() = saved
                override suspend fun write(session: StoredSession) { saved = session }
                override suspend fun clear() { saved = null }
                override suspend fun lastServerUrl() = "http://servidor"
            },
            appScope = scope,
            apiFor = { VeloraApi.create(it, engine) },
        ).also { runBlocking { it.restore() } },
    )

    @After fun tearDown() = scope.cancel()

    private var back = false

    private fun start() = compose.setContent {
        VeloraTheme {
            ActivityDetailScreen(
                viewModel { ActivityDetailViewModel(repository, UUID.fromString(id)) },
                backLabel = R.string.detail_back,
                onBack = { back = true },
                map = { title, track, position, _ ->
                    Text("Mapa de prueba: $title, ${track.properties.returnedPointCount} puntos")
                    position?.let { Text("Punto en el mapa: ${it.longitude}, ${it.latitude}") }
                },
            )
        }
    }

    private fun waitForText(text: String, substring: Boolean = false) =
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(text, substring = substring, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }

    @Test
    fun showsMetricsChartsLapsAndClimbs() {
        start()

        waitForText("Vuelta al Ajusco")
        waitForText("Mapa de prueba: Vuelta al Ajusco, 3 puntos")
        compose.onNodeWithText("El inicio y el fin de este recorrido están ocultos por tu privacidad (Configuración).", useUnmergedTree = true).assertExists()
        // Solo las métricas presentes; la de origen calculado lo dice.
        compose.onNodeWithText("60.3 km", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("148 ppm", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Calculada por Velora", useUnmergedTree = true).assertExists()
        assertTrue(compose.onAllNodesWithText("Potencia media", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithText("mar, 10 nov 2026, 07:05", useUnmergedTree = true).assertExists()

        waitForText("Gráficas")
        compose.onNodeWithText("mín. 2,300 m, máx. 2,450 m", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Altitud: mín. 2,300 m, máx. 2,450 m").performScrollTo().performTouchInput { click(center) }
        waitForText("En el km", substring = true)
        // El punto señalado se marca en el mapa (km 1.5 → la muestra 1 o 2, la que tenga posición).
        waitForText("Punto en el mapa: -99.2, 19.3")

        waitForText("Vuelta 2")
        waitForText("Del 1.0 km al 3.5 km")
        compose.onNodeWithText("Subida fuerte (más de 8 %)", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Importada de un archivo FIT de 121 kB el", substring = true, useUnmergedTree = true).assertExists()

        compose.onNodeWithText("Volver a actividades").performClick()
        assertTrue(back)
        // Las posiciones se piden con las series, para el punto del mapa.
        assertTrue(requests.any { it.contains("LATITUDE") && it.contains("LONGITUDE") })
    }

    @Test
    fun showsTheWatchRecordingWithItsAltitude() {
        start()

        waitForText("Grabación del reloj")
        compose.onNodeWithText("07:05–07:35", useUnmergedTree = true).performScrollTo()
        compose.onNodeWithText("Parcial", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("14.9 km", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("213 m", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("141 ppm", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("1,790", useUnmergedTree = true).assertExists()
        // Sin desnivel negativo ni FC máxima: no se muestran como guion.
        assertTrue(compose.onAllNodesWithText("FC máxima", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("Desnivel negativo", useUnmergedTree = true).fetchSemanticsNodes().size == 1)
        waitForText("Altitud del reloj")
        compose.onNodeWithContentDescription("Altitud: mín. 2,240 m, máx. 2,420 m").assertExists()
        compose.onNodeWithText("Se adjuntó sola porque coincide en tiempo con esta rodada.", substring = true, useUnmergedTree = true).assertExists()
        // La altitud del reloj se pide sin posición.
        assertTrue(requests.toString(), requests.any { it.contains("/secondary-recordings/") && it.endsWith("types=TIME%2CDISTANCE%2CALTITUDE") })
    }

    @Test
    fun withoutWatchRecordingsTheSectionIsAbsent() {
        watch = "[]"
        start()

        waitForText("Importada de un archivo FIT de 121 kB el", substring = true)
        compose.onNodeWithText("Grabación del reloj", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aZoomedMapAsksForAMoreDetailedTrackWithinTheApiLimits() {
        val viewModel = ActivityDetailViewModel(repository, UUID.fromString(id))
        val results = CopyOnWriteArrayList<Boolean>()
        // Con la pantalla montada, waitUntil hace avanzar el hilo principal, donde trabaja el ViewModel.
        start()
        waitForText("Vuelta al Ajusco")
        scope.launch {
            results += viewModel.trackAt(17) != null
            results += viewModel.trackAt(30) != null
            trackHidden = true
            results += viewModel.trackAt(18) == null
        }
        compose.waitUntil(5_000) { results.size == 3 }

        assertEquals(listOf(true, true, true), results.toList())
        assertTrue(requests.toString(), requests.any { it.endsWith("/track?zoom=17") })
        // Nunca más del máximo que acepta la API.
        assertTrue(requests.toString(), requests.any { it.endsWith("/track?zoom=22") })
    }

    @Test
    fun aStravaRideSaysWhereItCameFrom() {
        detail = DETAIL.replace("\"sourceType\":\"FIT\"", "\"sourceType\":\"STRAVA\"")
            .replace("\"format\":\"FIT\"", "\"format\":\"STRAVA\"")
        start()
        waitForText("Importada de Strava el", substring = true)
        compose.onNodeWithText("Importada de un archivo", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aFailingSectionDoesNotHideTheRest() {
        lapsFail = true
        start()

        waitForText("No pudimos cargar las vueltas.")
        compose.onNodeWithText("60.3 km", useUnmergedTree = true).assertExists()
        waitForText("Del 1.0 km al 3.5 km")
    }

    @Test
    fun aTrackHiddenByPrivacyIsExplained() {
        trackHidden = true
        start()
        waitForText("Tu privacidad de inicio y fin oculta todo este recorrido: es más corto que la distancia que ocultas.")
        compose.onNodeWithText("60.3 km", useUnmergedTree = true).assertExists()
    }

    @Test
    fun aDeletedRideAndNoNetworkAreExplained() {
        detailStatus = HttpStatusCode.NotFound
        start()
        waitForText("Esta rodada ya no existe. Quizá la borraste desde otro dispositivo.")
    }

    @Test
    fun withoutNetworkOffersToRetry() {
        offline = true
        start()
        waitForText("Sin conexión con el servidor. El detalle de una rodada necesita conexión.")
        offline = false
        compose.onNodeWithText("Reintentar").performClick()
        waitForText("Vuelta al Ajusco")
    }

    private companion object {
        const val TOKENS =
            """{"tokenType":"Bearer","accessToken":"a1","accessTokenExpiresIn":900,"refreshToken":"r1","refreshTokenExpiresIn":2592000}"""

        const val DETAIL = """
            {"id":"6f1c3c62-5a0e-4a4e-9a51-0b2c8f8d2f10","title":"Vuelta al Ajusco","startedAt":"2026-11-10T13:05:00Z",
             "localStartDate":"2026-11-10","subType":"MOUNTAIN_BIKE","distanceMeters":60250.5,"movingTimeSeconds":9000,
             "elapsedTimeSeconds":9600,"elevationGainMeters":900,"averageSpeedMps":6.69,"bikeId":null,
             "timeZone":"America/Mexico_City","sourceType":"FIT","deviceId":null,"elevationLossMeters":880,
             "maxSpeedMps":15.2,"averageHeartRateBpm":148,"maxHeartRateBpm":181,"averagePowerWatts":null,
             "maxPowerWatts":null,"averageCadenceRpm":82,
             "metricsProvenance":{"distanceMeters":"DEVICE_REPORTED","elevationGainMeters":"DERIVED"},
             "hasTrack":true,"streamTypes":["TIME","DISTANCE","ALTITUDE","HEART_RATE"],"lapCount":2,
             "originalFile":{"format":"FIT","sizeBytes":123456,"importedAt":"2026-11-10T20:00:00Z"}}"""

        const val TRACK = """
            {"type":"Feature","bbox":[-99.3,19.2,-99.1,19.4],
             "geometry":{"type":"MultiLineString","coordinates":[[[-99.3,19.2],[-99.2,19.3],[-99.1,19.4]]]},
             "properties":{"activityId":"6f1c3c62-5a0e-4a4e-9a51-0b2c8f8d2f10","pointCount":900,"returnedPointCount":3,
                           "zoom":14,"trimmed":true}}"""

        const val STREAMS = """
            {"sampleCount":4,"streams":{"TIME":[0,1000,2000,3000],"DISTANCE":[0,1000,2000,3000],
             "ALTITUDE":[2300,2350,null,2450],"HEART_RATE":[120,140,150,160],
             "LATITUDE":[null,19.3,null,19.5],"LONGITUDE":[null,-99.2,null,-99.0]}}"""

        const val WATCH = """
            [{"id":"9a8b7c6d-5e4f-4a3b-8c2d-1e0f9a8b7c6d","source":"WATCH","clientRecordingId":"1e2a3b4c-5d6e-4f70-8a9b-0c1d2e3f4a5b",
              "status":"ATTACHED","activityId":"6f1c3c62-5a0e-4a4e-9a51-0b2c8f8d2f10","attachedBy":"AUTO","completeness":"PARTIAL",
              "startedAt":"2026-11-10T13:05:30Z","endedAt":"2026-11-10T13:35:30Z","elapsedTimeSeconds":1800,
              "distanceMeters":14870,"elevationGainMeters":212.6,"elevationLossMeters":null,"pointCount":1790,
              "averageHeartRateBpm":141,"maxHeartRateBpm":null,"receivedAt":"2026-11-10T14:00:00Z"}]"""

        const val WATCH_STREAMS = """
            {"sampleCount":3,"streams":{"TIME":[0,10000,20000],"DISTANCE":[0,82.5,165],"ALTITUDE":[2240,2330,2420]}}"""

        const val LAPS = """
            {"items":[{"lapNumber":1,"startedAt":null,"elapsedTimeSeconds":4800,"timerTimeSeconds":4500,"distanceMeters":30000,
                       "averageSpeedMps":6.6,"maxSpeedMps":14,"averageHeartRateBpm":145,"maxHeartRateBpm":175,
                       "averageCadenceRpm":80,"averagePowerWatts":null,"maxPowerWatts":null},
                      {"lapNumber":2,"startedAt":null,"elapsedTimeSeconds":4800,"timerTimeSeconds":4500,"distanceMeters":30250,
                       "averageSpeedMps":6.7,"maxSpeedMps":15,"averageHeartRateBpm":151,"maxHeartRateBpm":181,
                       "averageCadenceRpm":84,"averagePowerWatts":null,"maxPowerWatts":null}]}"""

        const val CLIMBS = """
            {"activityId":"6f1c3c62-5a0e-4a4e-9a51-0b2c8f8d2f10","algorithmVersion":"climbs/1","available":true,
             "climbs":[{"startDistanceMeters":1000,"endDistanceMeters":3500,"lengthMeters":2500,"startAltitudeMeters":2300,
                        "endAltitudeMeters":2450,"elevationGainMeters":150,"averageGradePercent":6.0,"maxGradePercent":9.5}],
             "gradeDistribution":[{"fromPercent":null,"toPercent":-8,"distanceMeters":200},
                                  {"fromPercent":-8,"toPercent":-4,"distanceMeters":1000},
                                  {"fromPercent":-4,"toPercent":-1,"distanceMeters":5000},
                                  {"fromPercent":-1,"toPercent":1,"distanceMeters":30000},
                                  {"fromPercent":1,"toPercent":4,"distanceMeters":15000},
                                  {"fromPercent":4,"toPercent":8,"distanceMeters":8500},
                                  {"fromPercent":8,"toPercent":null,"distanceMeters":550}]}"""
    }
}
