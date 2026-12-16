package dev.karmakat.tbmieux.ui.trips

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Jetons « arrivée la plus tôt » de specs/08 §5 (texte, fond), clair et sombre. */
object TripTokens {
    const val FASTEST_TEXT_LIGHT = 0xFF1B7A3D
    const val FASTEST_BACKGROUND_LIGHT = 0xFFDFF3E5
    const val FASTEST_TEXT_DARK = 0xFF6FD08C
    const val FASTEST_BACKGROUND_DARK = 0xFF1D3B29
}

/** Couleurs de l'arrivée la plus tôt : (texte, fond). */
@Composable
fun fastestColors(): Pair<Color, Color> =
    if (isSystemInDarkTheme()) {
        Color(TripTokens.FASTEST_TEXT_DARK) to Color(TripTokens.FASTEST_BACKGROUND_DARK)
    } else {
        Color(TripTokens.FASTEST_TEXT_LIGHT) to Color(TripTokens.FASTEST_BACKGROUND_LIGHT)
    }
