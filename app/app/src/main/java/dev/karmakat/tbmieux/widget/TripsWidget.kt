package dev.karmakat.tbmieux.widget

import android.content.ComponentName
import android.content.Context
import android.appwidget.AppWidgetManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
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
import androidx.glance.color.ColorProvider
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.TripResultsSnapshot
import dev.karmakat.tbmieux.ui.trips.TripTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Widget des trajets (S9b) : nouveau widget Glance, distinct du widget des favoris (qui reste inchangé). Il n'a pas de
 * configuration : il liste tous les trajets dans leur ordre fixe. Lit le cache (trajets Room + [dev.karmakat.tbmieux.domain.TripResultsStore]),
 * jamais le réseau. Taille unique avec défilement (specs/08 §8 : pas d'adaptation à la taille en v1).
 */
class TripsWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Single

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val model = try {
            loadModel(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Lecture impossible : liste vide plutôt que le cadre d'erreur de Glance.
            TripsWidgetModelFactory(context.resources).create(emptyList(), TripResultsSnapshot(), context.widgetDependencies().clock.instant(), refreshing = false)
        }
        provideContent { TripsWidgetContent(model) }
    }

    companion object {
        suspend fun loadModel(context: Context): TripsWidgetUiModel {
            val deps = context.widgetDependencies()
            val tripWidget = checkNotNull(deps.tripWidget) { "Widget des trajets non fourni" }
            val trips = tripWidget.tripRepository.trips.first()
            val now = deps.clock.instant()
            val refreshing = isRefreshIndicatorShown(deps.widgetRefreshState.startedAt(), now)
            return TripsWidgetModelFactory(context.resources).create(trips, tripWidget.results.snapshot, now, refreshing)
        }

        suspend fun updateAllWidgets(context: Context) = TripsWidget().updateAll(context)
    }
}

/** Identifiants des widgets de trajets posés, d'après le système. */
fun systemLiveTripWidgetIds(context: Context): LiveWidgetIds = LiveWidgetIds {
    withContext(Dispatchers.IO) {
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, TripsWidgetReceiver::class.java)).toSet()
    }
}

private val HeaderHeight = 48.dp
private val RowMinHeight = 48.dp

private val FastestText = ColorProvider(day = Color(TripTokens.FASTEST_TEXT_LIGHT), night = Color(TripTokens.FASTEST_TEXT_DARK))

/** Corps du widget : une pure fonction de [model]. */
@Composable
fun TripsWidgetContent(model: TripsWidgetUiModel) {
    val context = LocalContext.current
    GlanceTheme {
        val colors = GlanceTheme.colors
        Column(
            modifier = GlanceModifier.fillMaxSize().appWidgetBackground().background(colors.widgetBackground).cornerRadius(16.dp),
        ) {
            Row(modifier = GlanceModifier.fillMaxWidth().height(HeaderHeight).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .fillMaxHeight()
                        .clickable(actionStartActivity(WidgetIntents.openApp(context)))
                        .semantics { contentDescription = model.headerDescription },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Column {
                        Text(
                            text = context.getString(R.string.widget_trips_title),
                            style = TextStyle(color = colors.onSurface, fontWeight = FontWeight.Bold, fontSize = 14.sp),
                            maxLines = 1,
                        )
                        model.updatedText?.let {
                            Text(text = it, style = TextStyle(color = colors.onSurfaceVariant, fontSize = 11.sp), maxLines = 1)
                        }
                    }
                }
                RefreshButton(model.refreshDescription, model.refreshing)
            }
            if (model.rows.isEmpty()) {
                Box(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .clickable(actionStartActivity(WidgetIntents.openApp(context)))
                        .semantics { contentDescription = model.emptyDescription.orEmpty() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = model.emptyText.orEmpty(), style = TextStyle(color = colors.onSurfaceVariant, fontSize = 13.sp), maxLines = 3)
                }
            } else {
                LazyColumn(modifier = GlanceModifier.fillMaxWidth().defaultWeight()) {
                    // Chaque ligne est un élément distinct (une description TalkBack complète chacune) ; tous ouvrent le détail du trajet.
                    items(model.rows.flatMap { it.lines() }, itemId = { it.id }) { line -> TripLine(line) }
                }
            }
        }
    }
}

/** Élément de liste : l'en-tête d'un trajet ou l'une de ses lignes d'itinéraire. */
private sealed interface WidgetLine {
    val id: Long
    val tripId: Long
    val description: String

    data class Header(val row: TripWidgetRow) : WidgetLine {
        override val id: Long get() = row.tripId * 10
        override val tripId: Long get() = row.tripId
        override val description: String get() = row.description
    }

    data class Itinerary(val row: TripWidgetRow, val line: TripWidgetItineraryLine) : WidgetLine {
        override val id: Long get() = row.tripId * 10 + line.number
        override val tripId: Long get() = row.tripId
        override val description: String get() = line.description
    }
}

private fun TripWidgetRow.lines(): List<WidgetLine> = listOf(WidgetLine.Header(this)) + itineraries.map { WidgetLine.Itinerary(this, it) }

@Composable
private fun TripLine(line: WidgetLine) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    val base = GlanceModifier
        .fillMaxWidth()
        .clickable(actionStartActivity(WidgetIntents.openTrip(context, line.tripId)))
        .semantics { contentDescription = line.description }
    when (line) {
        is WidgetLine.Header -> {
            val row = line.row
            val nameColor = if (row.dimmed) colors.onSurfaceVariant else colors.onSurface
            Row(
                modifier = base.height(if (row.dimmed) 40.dp else RowMinHeight).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = row.name,
                    style = TextStyle(color = nameColor, fontWeight = FontWeight.Bold, fontSize = if (row.dimmed) 12.sp else 15.sp),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
                if (row.dimmed) {
                    if (row.message != null) {
                        Text(text = row.message, style = TextStyle(color = colors.onSurfaceVariant, fontSize = 11.sp), maxLines = 1)
                    } else {
                        row.lineCodes.take(MAX_BADGES).forEach {
                            Spacer(modifier = GlanceModifier.width(4.dp))
                            LineBadgeWidget(it, fontSize = 10.sp)
                        }
                    }
                }
            }
        }
        is WidgetLine.Itinerary -> {
            val item = line.line
            Row(modifier = base.height(RowMinHeight).padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                item.lineCodes.take(MAX_BADGES).forEach {
                    LineBadgeWidget(it, fontSize = 13.sp)
                    Spacer(modifier = GlanceModifier.width(4.dp))
                }
                Spacer(modifier = GlanceModifier.defaultWeight())
                if (item.message != null) {
                    Text(text = item.message, style = TextStyle(color = colors.onSurfaceVariant, fontSize = 12.sp), maxLines = 1)
                } else {
                    Column(horizontalAlignment = Alignment.End) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val departure = checkNotNull(item.departureText)
                            if (item.theoretical) {
                                TheoreticalTime(departure, colors.onSurface, 15.sp)
                            } else {
                                Text(text = departure, style = TextStyle(color = colors.onSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp), maxLines = 1)
                            }
                            Spacer(modifier = GlanceModifier.width(4.dp))
                            Text(text = item.inText.orEmpty(), style = TextStyle(color = colors.onSurfaceVariant, fontSize = 11.sp), maxLines = 1)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            item.durationText?.let {
                                Text(text = it, style = TextStyle(color = colors.onSurfaceVariant, fontSize = 11.sp), maxLines = 1)
                                Spacer(modifier = GlanceModifier.width(6.dp))
                            }
                            item.arrivalText?.let {
                                Text(
                                    text = it,
                                    style = TextStyle(
                                        color = if (item.fastest) FastestText else colors.onSurfaceVariant,
                                        fontWeight = if (item.fastest) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = 12.sp,
                                    ),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Au plus quatre pastilles par ligne (le reste est dans le détail). */
private const val MAX_BADGES = 4
