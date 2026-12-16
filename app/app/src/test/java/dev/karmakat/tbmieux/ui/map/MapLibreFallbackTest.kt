package dev.karmakat.tbmieux.ui.map

import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import dev.karmakat.tbmieux.domain.CameraRequest
import dev.karmakat.tbmieux.domain.MapDefaults
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * La bibliothèque native de MapLibre ne se charge pas sous Robolectric (comme sur un appareil d'une ABI non fournie) : l'écran ne doit
 * pas planter mais passer au repli « sans fond de carte ».
 */
@RunWith(RobolectricTestRunner::class)
class MapLibreFallbackTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `MapLibre indisponible - pas de plantage, repli sans fond de carte signale`() {
        val reported = mutableListOf<Boolean>()
        compose.setContent {
            MapLibreSurface().Content(
                model = MapSurfaceModel(
                    stops = emptyList(),
                    selectedStopRef = null,
                    route = null,
                    camera = CameraRequest(0, MapDefaults.MERIGNAC, MapDefaults.DEFAULT_ZOOM),
                    center = MapDefaults.MERIGNAC,
                    zoom = MapDefaults.DEFAULT_ZOOM,
                    dark = false,
                ),
                callbacks = MapSurfaceCallbacks(onStopTapped = {}, onCameraIdle = { _, _, _ -> }, onBaseMapAvailable = { reported += it }),
                modifier = Modifier,
            )
        }
        compose.waitForIdle()
        assertEquals(listOf(false), reported)
    }
}
