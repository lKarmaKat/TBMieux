package dev.karmakat.tbmieux.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.background
import androidx.glance.layout.Alignment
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
import dev.karmakat.tbmieux.domain.AlertLevel
import kotlin.math.floor

/** Hauteurs des lignes de favori (deux lignes de texte : « arrêt ➜ direction » puis pastille et passages). */
internal val RowHeight = 52.dp
internal val MinTouchTarget = 48.dp

/** Hauteur réservée à la ligne d'échec d'actualisation (hors hauteur d'une ligne de favori). */
internal val FailureLineHeight = 16.dp

/**
 * Nombre de favoris affichés sur [total] pour un widget de [height] : autant de lignes entières que la hauteur le permet, sans
 * repère. La dernière ligne visible peut être coupée par le bas : elle signale que la liste défile. Toujours au moins un favori.
 * [reserved] : hauteur déjà prise par la ligne d'échec. Ne sert qu'au harnais statique (`staticRows`) et aux tests : la liste réelle
 * compose toutes les lignes et c'est RemoteViews qui les fait défiler.
 */
internal fun visibleFavorites(height: Dp, total: Int, reserved: Dp = 0.dp): Int {
    val fit = floor((height.value - reserved.value) / RowHeight.value).toInt().coerceAtLeast(1)
    return minOf(total, fit)
}

/**
 * Formats moyen et grand : une ligne par favori, dans une liste qui défile quand il y a plus de favoris que de place. Plus d'en-tête :
 * le bouton d'actualisation est au bout de la ligne « arrêt ➜ direction » du premier favori, « màj » n'apparaît que sur une donnée
 * de plus de 5 min. Chaque ligne est une seule cible TalkBack (description complète) qui ouvre E3.
 * Pure fonction de [model] : aucune règle, aucun accès aux données.
 */
@Composable
internal fun ListLayout(model: WidgetListUiModel, staticRows: Boolean = false) {
    val colors = GlanceTheme.colors
    val size = LocalSize.current
    val width = size.width
    val failed = model.refreshFailed && model.updatedText != null
    val visible = visibleFavorites(size.height, model.rows.size, if (failed) FailureLineHeight else 0.dp)
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(colors.widgetBackground)
            .cornerRadius(16.dp),
    ) {
        val first = model.rows.firstOrNull()?.favoriteId
        if (staticRows) {
            // Harnais de capture (Robolectric ne lance pas le service d'adaptateur d'une liste) : mêmes lignes, sans défilement.
            Column(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                model.rows.take(visible).forEach { row -> FavoriteRow(row, row.favoriteId == first, model, width) }
            }
        } else {
            LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                items(model.rows, itemId = { it.favoriteId }) { row -> FavoriteRow(row, row.favoriteId == first, model, width) }
            }
        }
        if (failed) {
            Text(
                text = checkNotNull(model.updatedText),
                style = TextStyle(color = colors.error, fontSize = WidgetTextSizes.updated),
                maxLines = 1,
                modifier = GlanceModifier.fillMaxWidth().height(FailureLineHeight).padding(start = 10.dp),
            )
        }
    }
}

/** « 4 min » → « 4 » : dans la ligne d'horaires, l'unité n'est écrite qu'une fois, après le dernier passage en minutes. */
internal val MinutesText = Regex("""^(\d+) min$""")

@Composable
private fun FavoriteRow(row: WidgetRowModel, isFirst: Boolean, model: WidgetListUiModel, width: Dp) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    val textColor: ColorProvider = if (row.dimmed) colors.onSurfaceVariant else colors.onSurface
    val secondaryColor: ColorProvider = colors.onSurfaceVariant
    Row(
        modifier = GlanceModifier.fillMaxWidth().height(RowHeight).padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Corps cliquable ; le bouton d'actualisation (premier favori seulement) est un frère, jamais un enfant.
        Column(
            modifier = GlanceModifier
                .defaultWeight()
                .fillMaxHeight()
                .clickable(actionStartActivity(WidgetIntents.openFavorite(context, row.favoriteId)))
                .semantics { contentDescription = row.description },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                Text(text = row.stopName, style = TextStyle(color = textColor, fontWeight = FontWeight.Bold, fontSize = WidgetTextSizes.stop), maxLines = 1)
                Text(
                    text = " ➜ ${row.directionLabel}",
                    style = TextStyle(color = secondaryColor, fontSize = WidgetTextSizes.stop),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                LineBadgeWidget(row.lineCode, fontSize = WidgetTextSizes.badge, alertDot = row.alert == AlertLevel.Perturbation)
                Spacer(modifier = GlanceModifier.width(10.dp))
                if (row.message != null) {
                    Text(text = row.message, style = TextStyle(color = secondaryColor, fontSize = WidgetTextSizes.badge), maxLines = 2)
                } else {
                    val passages = row.passages.mapIndexed { index, text ->
                        NextPassage(
                            text,
                            row.theoretical.getOrElse(index) { false },
                            row.approaching.getOrElse(index) { false },
                            row.late.getOrElse(index) { false },
                        )
                    }
                    // Largeur laissée aux passages : le widget moins la marge, le bouton (premier favori), la pastille, l'écart et « màj ».
                    val reserved = 10f + (if (isFirst) RefreshWidth.value else 0f) + badgeWidth(row.lineCode, WidgetTextSizes.badge) + 10f +
                        (row.updatedText?.let { 8f + it.length * WidgetTextSizes.updated.value * 0.55f } ?: 0f) + (if (row.alert == AlertLevel.Information) 22f else 0f)
                    PassagesLine(
                        fittingPassages(passages, (width.value - reserved).dp, WidgetTextSizes.first, WidgetTextSizes.next, WidgetTextSizes.unit),
                        textColor, secondaryColor, firstSize = WidgetTextSizes.first, nextSize = WidgetTextSizes.next, unitSize = WidgetTextSizes.unit,
                    )
                }
                AlertIcon(row.alert)
                row.updatedText?.let {
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    Text(text = it, style = TextStyle(color = secondaryColor, fontSize = WidgetTextSizes.updated), maxLines = 1)
                }
            }
        }
        if (isFirst) RefreshButton(model.refreshDescription, model.refreshing, fullHeight = true)
    }
}
