package dev.karmakat.tbmieux.ui.common

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.karmakat.tbmieux.domain.RouteColors
import dev.karmakat.tbmieux.domain.lineBadgeColors

/**
 * Pastille avec le code de la ligne. Purement décorative pour TalkBack : le texte accessible
 * (« Ligne 1, ... ») est porté par la ligne de liste qui la contient. Couleurs : [lineBadgeColors] (contraste >= 4,5) ; [official] : couleur
 * de `routes.txt` quand le GTFS est stocké (carte, C1).
 */
@Composable
fun LineBadge(code: String, modifier: Modifier = Modifier, name: String? = null, official: RouteColors? = null, large: Boolean = false) {
    val colors = remember(code, name, official) { lineBadgeColors(official, code, name) }.forTheme(isSystemInDarkTheme())
    Surface(
        modifier = modifier.defaultMinSize(minWidth = if (large) 56.dp else 44.dp, minHeight = if (large) 44.dp else 32.dp).clearAndSetSemantics { },
        shape = MaterialTheme.shapes.small,
        color = Color(colors.background),
        contentColor = Color(colors.text),
    ) {
        Text(
            text = code,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = if (large) 6.dp else 4.dp),
            style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}
