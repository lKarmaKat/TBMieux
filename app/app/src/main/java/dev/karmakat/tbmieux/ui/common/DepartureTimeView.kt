package dev.karmakat.tbmieux.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.DepartureDisplay

/**
 * Horaire d'un passage : texte court normal pour un temps réel ; pour un horaire théorique seul, l'icône « pas de suivi » suivie
 * de l'heure en petit. L'icône est décorative : la cible qui contient cette vue porte la description vocale (« à 14:32 selon
 * l'horaire théorique, sans temps réel »).
 */
@Composable
fun DepartureTimeView(
    departure: DepartureDisplay,
    formatter: DepartureTextFormatter,
    style: TextStyle,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = FontWeight.SemiBold,
) {
    if (formatter.isTheoretical(departure)) {
        Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_no_tracking),
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatter.short(departure),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else if (formatter.isApproaching(departure)) {
        Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(painter = painterResource(R.drawable.ic_approaching), contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.Unspecified)
            Text(text = formatter.short(departure), style = style, fontWeight = fontWeight)
        }
    } else {
        Text(text = formatter.short(departure), style = style, fontWeight = fontWeight, modifier = modifier)
    }
}
