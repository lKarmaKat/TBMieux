package dev.karmakat.tbmieux.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.karmakat.tbmieux.ui.map.MapSurface
import dev.karmakat.tbmieux.ui.map.MapSurfaceCallbacks
import dev.karmakat.tbmieux.ui.map.MapSurfaceModel

/** Fond de carte neutre des captures (MapLibre ne tourne pas sous Robolectric) : aplat, sans texte de débogage. */
class BlankMapSurface(private val dark: Boolean) : MapSurface {
    @Composable
    override fun Content(model: MapSurfaceModel, callbacks: MapSurfaceCallbacks, modifier: Modifier) {
        Box(modifier.background(if (dark) Color(0xFF2B2F36) else Color(0xFFE6E4DC)))
    }
}

/**
 * Captures d'écran des tests (Roborazzi) : références versionnées dans `specs/captures/reference/`, une par écran et par thème.
 * `./gradlew recordRoborazziDebug` les régénère, `verifyRoborazziDebug` échoue en cas de dérive ; `scripts/captures/` les compare aux maquettes.
 */
object ScreenshotSupport {
    /** Fichier de référence d'un écran dans un thème (`light` ou `dark`). */
    fun path(name: String, theme: String) = "$REFERENCE_DIR/$name-$theme.png"

    /** Relatif au module `app/app` (dossier de travail des tests). */
    const val REFERENCE_DIR = "../../specs/captures/reference"

    /** Maquette de chaque écran capturé (préfixe de nom), pour la relecture : voir specs/06 §Captures. */
    val MOCKUPS = mapOf(
        "carte-5-proches-mi-hauteur" to "specs/carte/maquette-volet-arrets.html (Proches, rendu à part)",
        "carte-6-proches-plein-ecran" to "specs/carte/maquette-volet-arrets.html (Proches, rendu à part)",
        "carte-1-arrets-proches" to "specs/carte/maquette-*-1-arret.png",
        "carte-7-proches-sans-position" to "aucune maquette (invite d'activation de la géolocalisation, décision C8)",
        "carte-2-fiche-mi-hauteur" to "specs/carte/fiche-*-1-fiche-mi-hauteur.png",
        "carte-4-fiche-un-sens" to "specs/carte/fiche-*-1-fiche-mi-hauteur.png",
        "carte-8-fiche-bus" to "aucune maquette (texte des bus, C5)",
        "carte-3-fiche-plein-ecran" to "specs/carte/fiche-*-2-fiche-plein-ecran.png",
    )
}
