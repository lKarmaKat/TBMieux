package dev.karmakat.tbmieux.ui.common

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.karmakat.tbmieux.domain.LineMode
import dev.karmakat.tbmieux.domain.RouteColors
import dev.karmakat.tbmieux.domain.lineBadgeColors
import dev.karmakat.tbmieux.domain.lineModeOf
import dev.karmakat.tbmieux.domain.lineModeOfRouteType

/** Mode de chaque ligne par code, d'après le GTFS (fourni par `TbmNavHost`) ; vide hors de l'application (configuration d'un widget). */
val LocalLineModes = staticCompositionLocalOf<Map<String, LineMode>> { emptyMap() }

/**
 * Pastille avec le code de la ligne, de la forme de son mode (spec 13, P1) : tram rond, bus carré (rectangle si le code est long),
 * car et train très arrondis, mode inconnu rectangle arrondi. Purement décorative pour TalkBack : le texte accessible
 * (« Ligne 1, ... ») est porté par la ligne de liste qui la contient. Couleurs : [lineBadgeColors] ; [official] : couleur et mode
 * de `routes.txt` quand le GTFS est stocké.
 */
@Composable
fun LineBadge(code: String, modifier: Modifier = Modifier, name: String? = null, official: RouteColors? = null, large: Boolean = false, huge: Boolean = false) {
    val colors = remember(code, name, official) { lineBadgeColors(official, code, name) }.forTheme(isSystemInDarkTheme())
    val mode = lineModeOfRouteType(official?.routeType) ?: LocalLineModes.current[code] ?: lineModeOf(null, code)
    val shape = when (mode) {
        LineMode.Tram -> CircleShape
        LineMode.Bus -> RoundedCornerShape(2.dp)
        LineMode.Coach, LineMode.Train -> RoundedCornerShape(12.dp)
        null -> MaterialTheme.shapes.small
    }
    val square = mode == LineMode.Tram || mode == LineMode.Bus
    val height = if (huge) 80.dp else if (large) (if (square) 56.dp else 44.dp) else 32.dp
    val width = if (square || huge) height else if (large) 56.dp else 44.dp
    Surface(
        modifier = modifier.defaultMinSize(minWidth = width, minHeight = height).clearAndSetSemantics { },
        shape = shape,
        color = Color(colors.background),
        contentColor = Color(colors.text),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = code,
                modifier = Modifier.padding(horizontal = if (square) 4.dp else 8.dp, vertical = 4.dp),
                style = if (huge) MaterialTheme.typography.displaySmall else if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
    }
}
