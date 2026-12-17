package dev.karmakat.tbmieux.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.AlertLevel

/** Hauteur de l'en-tête : le bouton d'actualisation y tient en 48 dp. */
private val HeaderHeight = 48.dp

/** Hauteurs des lignes de favori (cibles tactiles : au moins 48 dp). */
internal val RowHeightMedium = 48.dp
internal val RowHeightLarge = 52.dp
internal val MinTouchTarget = 48.dp

/**
 * Formats moyen et grand : en-tête (heure de mise à jour, actualisation) puis une ligne par favori, dans une liste qui défile
 * quand il y a plus de favoris que de place. Chaque ligne est une seule cible TalkBack (description complète) qui ouvre E3 ;
 * l'icône d'avertissement n'est pas une cible distincte (elle serait lue deux fois) : un appui dessus ouvre E3 comme la ligne.
 * Pure fonction de [model] : aucune règle, aucun accès aux données.
 */
@Composable
internal fun ListLayout(model: WidgetListUiModel, large: Boolean) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(colors.widgetBackground)
            .cornerRadius(16.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().height(HeaderHeight).padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Zone « mise à jour » : ouvre l'application (E1). Frère du bouton, jamais son parent.
            Box(
                modifier = GlanceModifier
                    .defaultWeight()
                    .fillMaxHeight()
                    .clickable(actionStartActivity(WidgetIntents.openApp(context)))
                    .semantics { contentDescription = model.headerDescription },
                contentAlignment = Alignment.CenterStart,
            ) {
                Column {
                    if (large) {
                        Text(
                            text = context.getString(R.string.app_name),
                            style = TextStyle(color = colors.onSurface, fontWeight = FontWeight.Bold, fontSize = 14.sp),
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = model.updatedText ?: context.getString(R.string.widget_not_loaded),
                        style = TextStyle(color = colors.onSurfaceVariant, fontSize = 12.sp),
                        maxLines = 1,
                    )
                }
            }
            RefreshButton(model.refreshDescription, model.refreshing)
        }
        LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
            items(model.rows, itemId = { it.favoriteId }) { row -> FavoriteRow(row, large) }
        }
    }
}

@Composable
private fun FavoriteRow(row: WidgetRowModel, large: Boolean) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    val textColor: ColorProvider = if (row.dimmed) colors.onSurfaceVariant else colors.onSurface
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .height(if (large) RowHeightLarge else RowHeightMedium)
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clickable(actionStartActivity(WidgetIntents.openFavorite(context, row.favoriteId)))
            .semantics { contentDescription = row.description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineBadgeWidget(row.lineCode, fontSize = 14.sp, alertDot = row.alert == AlertLevel.Perturbation)
        Spacer(modifier = GlanceModifier.width(8.dp))
        Column(modifier = GlanceModifier.defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
            Text(text = row.stopName, style = TextStyle(color = textColor, fontWeight = FontWeight.Medium, fontSize = 13.sp), maxLines = 1)
            Text(text = row.directionLabel, style = TextStyle(color = colors.onSurfaceVariant, fontSize = 11.sp), maxLines = 1)
        }
        Spacer(modifier = GlanceModifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End, verticalAlignment = Alignment.CenterVertically) {
            if (row.message != null) {
                Text(text = row.message, style = TextStyle(color = colors.onSurfaceVariant, fontSize = 12.sp), maxLines = 2)
            } else {
                row.passages.forEachIndexed { index, text ->
                    if (row.theoretical.getOrElse(index) { false }) {
                        TheoreticalTime(text, colors.onSurfaceVariant, 12.sp)
                    } else if (row.late.getOrElse(index) { false } && !row.approaching.getOrElse(index) { false }) {
                        LateTime(
                            text, textColor,
                            if (index == 0) (if (large) 18.sp else 16.sp) else 12.sp,
                            if (index == 0) FontWeight.Bold else FontWeight.Normal,
                        )
                    } else if (row.approaching.getOrElse(index) { false }) {
                        ApproachingTime(
                            text, textColor,
                            if (index == 0) (if (large) 18.sp else 16.sp) else 12.sp,
                            if (index == 0) FontWeight.Bold else FontWeight.Normal,
                        )
                    } else {
                        Text(
                            text = text,
                            style = TextStyle(
                                color = textColor,
                                fontWeight = if (index == 0) FontWeight.Bold else FontWeight.Normal,
                                fontSize = if (index == 0) (if (large) 18.sp else 16.sp) else 12.sp,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        AlertIcon(row.alert)
    }
}
