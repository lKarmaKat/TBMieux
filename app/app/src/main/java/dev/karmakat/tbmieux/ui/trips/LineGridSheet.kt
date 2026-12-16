package dev.karmakat.tbmieux.ui.trips

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredSizeIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.LineGridFilter
import dev.karmakat.tbmieux.domain.LineGridItem
import dev.karmakat.tbmieux.domain.LineSection
import dev.karmakat.tbmieux.domain.LineSummary
import dev.karmakat.tbmieux.domain.RouteColors
import dev.karmakat.tbmieux.domain.ServedLines
import dev.karmakat.tbmieux.domain.buildLineGrid
import dev.karmakat.tbmieux.domain.defaultLineFilter
import dev.karmakat.tbmieux.domain.lineBadgeColors
import java.util.Locale

/** Colonnes de la grille (specs/10) : ~67 dp par pastille sur 400 dp, jamais moins de 48 dp jusqu'à 320 dp. */
const val LINE_GRID_COLUMNS = 5

/** Étiquettes des tests : la grille, ses filtres, le bouton de validation, l'avertissement et chaque pastille. */
const val LINE_GRID_TAG = "line_grid"
const val LINE_GRID_FILTER_SERVED_TAG = "line_grid_filter_served"
const val LINE_GRID_FILTER_ALL_TAG = "line_grid_filter_all"
const val LINE_GRID_CONFIRM_TAG = "line_grid_confirm"
const val LINE_GRID_WARNING_TAG = "line_grid_warning"
const val LINE_GRID_CLOSE_TAG = "line_grid_close"
const val LINE_GRID_CHECK_TAG = "line_grid_check"
const val LINE_GRID_LOADING_TAG = "line_grid_loading"
fun lineGridCellTag(lineRef: String) = "line_cell_$lineRef"

/** Part de la hauteur de l'écran occupée par la feuille (specs/10 : ~86 %). */
private const val SHEET_HEIGHT_FRACTION = 0.86f

/** Libellé du type de ligne d'une section (« Tram », « Bus », « Bus de nuit », « Autre »), pour le champ et TalkBack. */
@Composable
fun lineKindLabel(section: LineSection): String = stringResource(
    when (section) {
        LineSection.Tram -> R.string.line_kind_tram
        LineSection.Bus -> R.string.line_kind_bus
        LineSection.Night -> R.string.line_kind_night
        LineSection.Other -> R.string.line_kind_other
    },
)

/**
 * Choix de la ligne en grille de pastilles (specs/10), dans une feuille modale ouverte depuis le champ « Ligne » : sections Tram,
 * Bus, Bus de nuit, Autres ; filtre « Lignes de l'arrêt » / « Toutes les lignes » quand l'arrêt de montée est déjà choisi
 * ([served] ; pendant sa lecture, [servedLoading], un indicateur remplace la grille pour qu'elle n'affiche pas « toutes » puis saute) ; un choix en deux temps (toucher une pastille, puis le bouton) : [onPick] n'est appelé que par le bouton.
 * Fermeture : ✕, toucher le fond, Retour ([onDismiss]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LineGridSheet(
    lines: List<LineSummary>,
    colors: Map<String, RouteColors>,
    served: ServedLines?,
    servedLoading: Boolean = false,
    onPick: (LineSummary) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // Le filtre choisi par l'utilisateur l'emporte ; sans choix, il suit les données (les lignes de l'arrêt arrivent après l'ouverture).
    var chosenFilter by rememberSaveable { mutableStateOf<LineGridFilter?>(null) }
    var selectedRef by rememberSaveable { mutableStateOf<String?>(null) }
    val filter = chosenFilter ?: defaultLineFilter(served)
    val sections = remember(lines, colors, served, filter) { buildLineGrid(lines, colors, served, filter) }
    val selected = remember(selectedRef, sections) {
        sections.asSequence().flatMap { it.items }.firstOrNull { it.line.lineRef == selectedRef }
    }
    // Le filtre masque la ligne sélectionnée : la sélection est abandonnée (le bouton redevient « Choisir une ligne »), pas gardée cachée.
    LaunchedEffect(selected, selectedRef, servedLoading) {
        if (!servedLoading && selectedRef != null && selected == null) selectedRef = null
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxHeight(SHEET_HEIGHT_FRACTION).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.trip_picker_lines),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp).testTag(LINE_GRID_CLOSE_TAG)) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.line_grid_close))
                }
            }
            if (!servedLoading && served != null && served.lineRefs.isNotEmpty()) {
                Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = filter == LineGridFilter.Served,
                        onClick = { chosenFilter = LineGridFilter.Served },
                        label = { Text(stringResource(R.string.line_grid_filter_served)) },
                        modifier = Modifier.testTag(LINE_GRID_FILTER_SERVED_TAG),
                    )
                    FilterChip(
                        selected = filter == LineGridFilter.All,
                        onClick = { chosenFilter = LineGridFilter.All },
                        label = { Text(stringResource(R.string.line_grid_filter_all)) },
                        modifier = Modifier.testTag(LINE_GRID_FILTER_ALL_TAG),
                    )
                }
            }
            if (servedLoading) {
                Box(Modifier.weight(1f).fillMaxWidth().testTag(LINE_GRID_LOADING_TAG), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (sections.isEmpty()) {
                Text(stringResource(R.string.line_grid_empty), modifier = Modifier.padding(vertical = 16.dp).weight(1f))
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(LINE_GRID_COLUMNS),
                    modifier = Modifier.weight(1f).testTag(LINE_GRID_TAG),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    sections.forEach { group ->
                        item(key = "section_${group.section}", span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                stringResource(sectionTitle(group.section)),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 8.dp).semantics { heading() },
                            )
                        }
                        items(group.items, key = { it.line.lineRef }) { item ->
                            LineCell(item, selected = item.line.lineRef == selectedRef, onClick = { selectedRef = item.line.lineRef })
                        }
                    }
                }
            }
            val warning = selected?.takeIf { it.dimmed && served != null && !servedLoading }
            if (warning != null && served != null) {
                Text(
                    stringResource(R.string.line_grid_warning, warning.line.code, served.stop.name),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp).testTag(LINE_GRID_WARNING_TAG).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            Button(
                onClick = { selected?.let { onPick(it.line) } },
                enabled = selected != null,
                modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).padding(vertical = 8.dp).testTag(LINE_GRID_CONFIRM_TAG),
            ) {
                Text(
                    if (selected != null) stringResource(R.string.line_grid_confirm, selected.line.code) else stringResource(R.string.line_grid_confirm_disabled),
                )
            }
        }
    }
}

private fun sectionTitle(section: LineSection): Int = when (section) {
    LineSection.Tram -> R.string.line_grid_section_tram
    LineSection.Bus -> R.string.line_grid_section_bus
    LineSection.Night -> R.string.line_grid_section_night
    LineSection.Other -> R.string.line_grid_section_other
}

/**
 * Pastille de la grille : ronde pour le tram, carrée sinon ; sélection = anneau + coche (jamais la couleur seule) ; ligne qui ne
 * dessert pas l'arrêt = estompée mais choisissable. TalkBack : « Ligne 34, bus, sélectionnée, bouton » (une seule annonce, posée
 * par `clearAndSetSemantics` sur la zone tactile elle-même).
 */
@Composable
private fun LineCell(item: LineGridItem, selected: Boolean, onClick: () -> Unit) {
    val code = item.line.code
    val colors = remember(item) { lineBadgeColors(item.official, code, item.line.name) }.forTheme(isSystemInDarkTheme())
    val shape = if (item.section == LineSection.Tram) CircleShape else RoundedCornerShape(10.dp)
    val kind = lineKindLabel(item.section).lowercase(Locale.ROOT)
    val description = stringResource(if (item.dimmed) R.string.line_grid_cell_not_served else R.string.line_grid_cell, code, kind)
    val selectedState = stringResource(R.string.line_grid_cell_selected)
    val ringColor = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            // Toujours une cible de 48 dp, quelle que soit la largeur de la colonne (requiredSizeIn passe outre les contraintes du parent).
            .requiredSizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .alpha(if (item.dimmed) 0.4f else 1f)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                testTag = lineGridCellTag(item.line.lineRef)
                contentDescription = description
                if (selected) stateDescription = selectedState
                role = Role.Button
                onClick { onClick(); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().background(Color(colors.background)), contentAlignment = Alignment.Center) {
            Text(
                text = code,
                color = Color(colors.text),
                fontWeight = FontWeight.Bold,
                fontSize = when {
                    code.length <= 2 -> 20.sp
                    code.length == 3 -> 16.sp
                    else -> 11.sp
                },
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(2.dp),
            )
        }
        // L'anneau est dessiné par-dessus la pastille : sa taille ne change pas à la sélection.
        if (selected) Box(Modifier.matchParentSize().border(BorderStroke(4.dp, ringColor), shape))
        if (selected) {
            Icon(
                Icons.Default.Check,
                contentDescription = null,
                tint = Color(colors.text),
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(16.dp).testTag(LINE_GRID_CHECK_TAG),
            )
        }
    }
}
