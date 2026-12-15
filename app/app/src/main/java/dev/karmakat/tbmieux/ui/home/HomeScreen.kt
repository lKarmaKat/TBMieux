package dev.karmakat.tbmieux.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.karmakat.tbmieux.R
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private val ParisZone: ZoneId = ZoneId.of("Europe/Paris")

@Composable
fun HomeScreen(viewModel: HomeViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    HomeContent(state)
}

@Composable
fun HomeContent(state: HomeUiState) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
                Text(text = stringResource(R.string.home_lines_count, state.lineCount))
                Text(text = stringResource(R.string.home_stops_count, state.stopPointCount))
                Text(
                    text = state.lastUpdated?.let {
                        val formatted = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
                            .withLocale(Locale.getDefault())
                            .withZone(ParisZone)
                            .format(it)
                        stringResource(R.string.home_last_updated, formatted)
                    } ?: stringResource(R.string.home_never_updated),
                )
            }
        }
    }
}
