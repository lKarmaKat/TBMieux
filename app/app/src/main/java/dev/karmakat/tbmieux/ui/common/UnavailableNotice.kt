package dev.karmakat.tbmieux.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.heading
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.RefreshFailure

/** Cause affichée sous « Données indisponibles » : réseau, sinon serveur (l'erreur de stockage est présentée comme serveur). */
fun dataUnavailableMessageRes(failure: RefreshFailure): Int =
    if (failure == RefreshFailure.Network) R.string.data_unavailable_network else R.string.data_unavailable_server

/**
 * « Données indisponibles » : rien n'est chargé (aucun cache) et la récupération a échoué. Distinct de « Aucun passage prévu »
 * (donnée valide, service terminé). [onRetry] relance la récupération ; [retryEnabled] est faux pendant qu'une actualisation tourne.
 */
@Composable
fun UnavailableNotice(failure: RefreshFailure, onRetry: () -> Unit, modifier: Modifier = Modifier, retryEnabled: Boolean = true) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 24.dp).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.data_unavailable_title), modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(stringResource(dataUnavailableMessageRes(failure)), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        Button(onClick = onRetry, enabled = retryEnabled) { Text(stringResource(R.string.data_unavailable_retry)) }
    }
}
