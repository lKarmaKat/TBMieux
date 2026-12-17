package dev.karmakat.tbmieux.widget

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.AlertLevel
import kotlin.math.floor

/** Hauteurs des lignes de favori (deux lignes de texte : « arrêt ➜ direction » puis pastille et passages). */
internal val RowHeight = 52.dp
internal val MinTouchTarget = 48.dp

/** Hauteur réservée au repère « + N autres favoris » et à la ligne d'échec d'actualisation (hors hauteur d'une ligne de favori). */
internal val MoreMarkerHeight = 18.dp
internal val FailureLineHeight = 16.dp

/**
 * Nombre de favoris affichés sur [total] pour un widget de [height] : autant que la hauteur le permet. Si tout ne tient pas, le
 * repère « + N autres favoris » prend sa place en bas (donc une ligne de moins au besoin). Toujours au moins un favori.
 * [reserved] : hauteur déjà prise par la ligne d'échec.
 */
internal fun visibleFavorites(height: Dp, total: Int, reserved: Dp = 0.dp): Int {
    val available = height.value - reserved.value
    val fit = floor(available / RowHeight.value).toInt().coerceAtLeast(1)
    if (total <= fit) return total
    return floor((available - MoreMarkerHeight.value) / RowHeight.value).toInt().coerceAtLeast(1)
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
    val hidden = model.rows.size - visible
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
        if (hidden > 0) {
            // Repère : favoris cachés (la liste défile). Le texte est lu tel quel par TalkBack, il n'a pas de cible propre.
            Text(
                text = LocalContext.current.resources.getQuantityString(R.plurals.widget_more_favorites, hidden, hidden),
                style = TextStyle(color = colors.onSurfaceVariant, fontSize = 11.sp),
                maxLines = 1,
                modifier = GlanceModifier.fillMaxWidth().height(MoreMarkerHeight).padding(start = 10.dp),
            )
        }
        if (failed) {
            Text(
                text = checkNotNull(model.updatedText),
                style = TextStyle(color = colors.error, fontSize = 11.sp),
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
                Text(text = row.stopName, style = TextStyle(color = textColor, fontWeight = FontWeight.Bold, fontSize = 14.sp), maxLines = 1)
                Text(
                    text = " ➜ ${row.directionLabel}",
                    style = TextStyle(color = secondaryColor, fontSize = 14.sp),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                LineBadgeWidget(row.lineCode, fontSize = 15.sp, alertDot = row.alert == AlertLevel.Perturbation)
                Spacer(modifier = GlanceModifier.width(10.dp))
                if (row.message != null) {
                    Text(text = row.message, style = TextStyle(color = secondaryColor, fontSize = 15.sp), maxLines = 2)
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
                    val reserved = 10f + (if (isFirst) RefreshWidth.value else 0f) + badgeWidth(row.lineCode, 15.sp) + 10f +
                        (row.updatedText?.let { 8f + it.length * 11f * 0.55f } ?: 0f) + (if (row.alert == AlertLevel.Information) 22f else 0f)
                    PassagesLine(
                        fittingPassages(passages, (width.value - reserved).dp, 24.sp, 17.sp, 14.sp),
                        textColor, secondaryColor, firstSize = 24.sp, nextSize = 17.sp,
                    )
                }
                AlertIcon(row.alert)
                row.updatedText?.let {
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    Text(text = it, style = TextStyle(color = secondaryColor, fontSize = 11.sp), maxLines = 1)
                }
            }
        }
        if (isFirst) RefreshButton(model.refreshDescription, model.refreshing, fullHeight = true)
    }
}
