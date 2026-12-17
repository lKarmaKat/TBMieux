package dev.karmakat.tbmieux.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.AlertLevel
import dev.karmakat.tbmieux.domain.lineBadgeColors

/** Présentation retenue selon la taille réellement donnée au widget. */
enum class WidgetVariant { Compact, Medium, Large }

/**
 * Tailles de référence des formats (le widget est en `SizeMode.Exact` : [LocalSize] est la taille réelle donnée par le lanceur,
 * ces valeurs ne servent qu'à choisir la présentation, voir [variantOf]). Objectifs de conception (specs/03), à ajuster sur
 * appareil réel ; grille usuelle des lanceurs (n cellules ≈ 70n − 30 dp) : 3×2 donne ~180×110 dp, 4×3 ~250×180 dp.
 */
object WidgetSizes {
    val CompactNarrow = DpSize(140.dp, 48.dp)

    /** Plus large : « màj HH:mm » et plusieurs passages à côté de la pastille. */
    val CompactWide = DpSize(180.dp, 48.dp)

    /** Moyen (3 cellules de large) : une liste de favoris, autant que la hauteur le permet. */
    val Medium = DpSize(180.dp, 104.dp)

    /** Grand (4×3 et plus) : même présentation que le moyen, avec plus de place. */
    val Large = DpSize(250.dp, 180.dp)

    /** Variante de mise en page pour la taille [size] fournie par Glance (la plus grande référence qui tient). */
    fun variantOf(size: DpSize): WidgetVariant = when {
        size.width >= Large.width && size.height >= Large.height -> WidgetVariant.Large
        size.width >= Medium.width && size.height >= Medium.height -> WidgetVariant.Medium
        else -> WidgetVariant.Compact
    }
}

/** Corps du widget compact : une pure fonction de [model] (aucune règle, aucun accès aux données). */
@Composable
fun CompactWidgetContent(model: WidgetUiModel) {
    val context = LocalContext.current
    GlanceTheme {
        CompactLayout(model, bodyIntent(context, model))
    }
}

/**
 * Contenu du widget : compact, ou liste (moyen/grand) selon [LocalSize]. Un widget sans favori garde la mise en page compacte
 * à toute taille (« Aucun favori — touchez pour configurer »).
 */
@Composable
fun WidgetContent(models: WidgetModels, staticRows: Boolean = false) {
    val context = LocalContext.current
    val variant = WidgetSizes.variantOf(LocalSize.current)
    GlanceTheme {
        if (variant == WidgetVariant.Compact || models.list.rows.isEmpty()) {
            CompactLayout(models.compact, bodyIntent(context, models.compact))
        } else {
            ListLayout(models.list, staticRows = staticRows)
        }
    }
}

/** Intent du corps du widget : détail du favori, ou configuration quand il n'y a aucun favori. */
fun bodyIntent(context: Context, model: WidgetUiModel): Intent = when (val target = model.target) {
    is WidgetTarget.Favorite -> WidgetIntents.openFavorite(context, target.favoriteId)
    WidgetTarget.Configure -> WidgetIntents.configure(context, model.appWidgetId)
}

/**
 * Tailles du compact selon la hauteur réelle : tout grandit avec la hauteur (base à [CompactBaseHeight]), de sorte que le contenu
 * remplisse le widget sans bande vide.
 */
internal data class CompactMetrics(
    val stop: TextUnit,
    val badge: TextUnit,
    val first: TextUnit,
    val next: TextUnit,
    val unit: TextUnit,
    val updated: TextUnit,
    val gap: Dp,
) {
    companion object {
        /** La largeur plafonne l'agrandissement (base à [CompactBaseWidth]) : le texte ne doit pas se tronquer pour remplir la hauteur. */
        fun forSize(size: DpSize): CompactMetrics {
            val k = minOf(size.height.value / CompactBaseHeight.value, size.width.value / CompactBaseWidth.value).coerceIn(1f, CompactMaxScale)
            return CompactMetrics(
                stop = (13 * k).sp, badge = (15 * k).sp, first = (22 * k).sp, next = (16 * k).sp,
                unit = (14 * k).sp, updated = (11 * k).sp, gap = (10 * k).dp,
            )
        }
    }
}

/** Hauteur pour laquelle les tailles de base du compact sont dessinées ; en dessous, pas de réduction. */
internal val CompactBaseHeight = 56.dp

/** Largeur pour laquelle les tailles de base tiennent (le compact étroit, 140 dp, ne grandit pas ; 180 dp : ×1,2). */
internal val CompactBaseWidth = 150.dp
private const val CompactMaxScale = 1.8f

/** Hauteur approximative d'une ligne de texte de [size] (interligne de la police par défaut). */
private fun lineHeight(size: TextUnit): Float = size.value * 1.3f

@Composable
private fun CompactLayout(model: WidgetUiModel, bodyIntent: Intent) {
    val colors = GlanceTheme.colors
    val textColor: ColorProvider = if (model.dimmed) colors.onSurfaceVariant else colors.onSurface
    val secondaryColor: ColorProvider = colors.onSurfaceVariant
    val size = LocalSize.current
    val m = CompactMetrics.forSize(size)
    val showUpdated = model.updatedText != null && (model.updatedRequired || model.refreshFailed)
    // Largeur laissée aux passages : le widget moins la marge, le bouton, la pastille, l'écart et la mention « màj » éventuelle.
    val reserved = 10f + RefreshWidth.value + badgeWidth(model.lineCode, m.badge) + m.gap.value +
        (if (showUpdated) 8f + checkNotNull(model.updatedText).length * m.updated.value * 0.55f else 0f)
    // Le bouton d'actualisation est au bout de la ligne du haut : sa zone va du haut du widget au bas de cette ligne.
    val topLine = lineHeight(m.stop)
    val content = topLine + maxOf(lineHeight(m.first), lineHeight(m.badge) + 8f)
    val refreshZone = ((size.height.value - content) / 2f + topLine).coerceAtLeast(24f).dp

    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(colors.widgetBackground)
            .cornerRadius(16.dp)
            .padding(start = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // Corps cliquable (une seule cible TalkBack décrite en entier) ; le bouton est un frère, jamais un enfant.
        // Les deux espaceurs élastiques centrent le contenu verticalement, quelle que soit la hauteur.
        Column(
            modifier = GlanceModifier
                .defaultWeight()
                .fillMaxHeight()
                .clickable(actionStartActivity(bodyIntent))
                .semantics { contentDescription = model.bodyDescription },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(modifier = GlanceModifier.defaultWeight())
            // Ligne du haut : « arrêt ➜ direction », sur toute la largeur jusqu'au bouton d'actualisation.
            model.stopName?.let { stop ->
                Row(modifier = GlanceModifier.fillMaxWidth()) {
                    Text(text = stop, style = TextStyle(color = textColor, fontWeight = FontWeight.Bold, fontSize = m.stop), maxLines = 1)
                    model.directionLabel?.let { direction ->
                        Text(
                            text = " ➜ $direction",
                            style = TextStyle(color = secondaryColor, fontSize = m.stop),
                            maxLines = 1,
                            modifier = GlanceModifier.defaultWeight(),
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                model.lineCode?.let { code ->
                    LineBadgeWidget(code, fontSize = m.badge, alertDot = model.alert == AlertLevel.Perturbation)
                    Spacer(modifier = GlanceModifier.width(m.gap))
                }
                if (model.isDeparture) {
                    val passages = fittingPassages(
                        listOf(NextPassage(model.primaryText, model.primaryTheoretical, model.primaryApproaching, model.primaryLate)) + model.nextPassages,
                        (size.width.value - reserved).dp, m.first, m.next, m.unit,
                    )
                    PassagesLine(passages, textColor, secondaryColor, m.first, nextSize = m.next, unitSize = m.unit)
                } else {
                    Text(text = model.primaryText, style = TextStyle(color = secondaryColor, fontSize = m.badge), maxLines = 2)
                }
                AlertIcon(model.alert)
                if (showUpdated) {
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    // Échec de l'actualisation : en rouge ; sinon « màj » discret (donnée de plus de 5 min).
                    Text(
                        text = checkNotNull(model.updatedText),
                        style = TextStyle(color = if (model.refreshFailed) colors.error else secondaryColor, fontSize = m.updated),
                        maxLines = 1,
                    )
                }
            }
            Spacer(modifier = GlanceModifier.defaultWeight())
        }
        RefreshButton(model.refreshDescription, model.refreshing, zoneHeight = refreshZone)
    }
}

/** Largeur réservée au bouton d'actualisation (cible tactile ≥ 44 dp de large). */
internal val RefreshWidth = 44.dp

/** Largeur estimée d'une pastille de ligne (police de [fontSize], marge de 8 dp de chaque côté). */
internal fun badgeWidth(code: String?, fontSize: TextUnit): Float =
    if (code == null) 0f else maxOf(30f, code.length * fontSize.value * 0.62f + 16f)

/** Largeur estimée (dp) d'une ligne de [passages] : chiffres ≈ 0,56 em, séparateurs « · », icônes, unité « min » écrite une fois. */
internal fun estimatedPassagesWidth(passages: List<NextPassage>, first: TextUnit, next: TextUnit, unit: TextUnit): Float {
    var width = 0f
    val lastMinutes = passages.indexOfLast { MinutesText.matches(it.text) }
    passages.forEachIndexed { index, passage ->
        val size = if (index == 0) first else next
        val text = MinutesText.find(passage.text)?.groupValues?.get(1) ?: passage.text
        if (index > 0) width += 3 * next.value * 0.35f
        width += text.length * size.value * 0.56f
        width += when {
            passage.theoretical -> 16f
            passage.approaching -> size.value + 5f
            passage.late -> size.value + 3f
            else -> 0f
        }
        if (index == lastMinutes) width += 4 * unit.value * 0.5f
    }
    return width
}

/** Les premiers passages de [passages] qui tiennent dans [available] (au moins un : le premier est toujours affiché). */
internal fun fittingPassages(passages: List<NextPassage>, available: Dp, first: TextUnit, next: TextUnit, unit: TextUnit): List<NextPassage> {
    var count = passages.size.coerceAtMost(3)
    while (count > 1 && estimatedPassagesWidth(passages.take(count), first, next, unit) > available.value) count--
    return passages.take(count)
}

/**
 * Passages sur une ligne : le premier en gros, les suivants en plus petit, séparés par « · ». L'unité « min » n'est écrite qu'une
 * fois, après le dernier passage en minutes (« 1 · 8 min · 23:30 »).
 */
@Composable
internal fun PassagesLine(passages: List<NextPassage>, textColor: ColorProvider, secondaryColor: ColorProvider, firstSize: TextUnit, nextSize: TextUnit, unitSize: TextUnit = 14.sp) {
    val lastMinutes = passages.indexOfLast { MinutesText.matches(it.text) }
    passages.forEachIndexed { index, passage ->
        val first = index == 0
        val size = if (first) firstSize else nextSize
        val weight = if (first) FontWeight.Bold else FontWeight.Normal
        if (!first) Text(text = " · ", style = TextStyle(color = secondaryColor, fontSize = nextSize), maxLines = 1)
        val text = MinutesText.find(passage.text)?.groupValues?.get(1) ?: passage.text
        when {
            passage.theoretical -> TheoreticalTime(text, secondaryColor, if (first) firstSize else nextSize)
            passage.approaching -> ApproachingTime(text, textColor, size, weight)
            passage.late -> LateTime(text, textColor, size, weight)
            else -> Text(
                text = text,
                style = TextStyle(color = if (first) textColor else secondaryColor, fontWeight = weight, fontSize = size),
                maxLines = 1,
            )
        }
        if (index == lastMinutes) Text(text = " min", style = TextStyle(color = secondaryColor, fontSize = unitSize), maxLines = 1)
    }
}

/**
 * Pastille de ligne du widget : couleurs de [lineBadgeColors] (jour/nuit gérés par Glance), texte décoratif : la description
 * est portée par la cible qui contient la pastille.
 */
@Composable
internal fun LineBadgeWidget(code: String, fontSize: TextUnit, name: String? = null, alertDot: Boolean = false) {
    Box(contentAlignment = Alignment.TopEnd) {
        LineBadgeBody(code, fontSize, name)
        if (alertDot) AlertDot()
    }
}

/** Petit point rouge posé au-dessus du coin de la pastille : perturbation en cours, sans le triangle alarmiste. Décoratif (la description du corps le dit). */
@Composable
private fun AlertDot() {
    Box(
        modifier = GlanceModifier.size(9.dp).background(GlanceTheme.colors.error).cornerRadius(5.dp),
    ) {}
}

@Composable
private fun LineBadgeBody(code: String, fontSize: TextUnit, name: String?) {
    val colors = lineBadgeColors(code, name)
    Box(
        modifier = GlanceModifier
            .background(ColorProvider(day = Color(colors.light.background), night = Color(colors.dark.background)))
            .cornerRadius(8.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = code,
            style = TextStyle(
                color = ColorProvider(day = Color(colors.light.text), night = Color(colors.dark.text)),
                fontWeight = FontWeight.Bold,
                fontSize = fontSize,
            ),
            maxLines = 1,
        )
    }
}

/** Horaire théorique seul : icône « pas de suivi » (décorative, la description du corps le dit) puis l'heure en petit. */
@Composable
internal fun TheoreticalTime(text: String, color: ColorProvider, fontSize: TextUnit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(
            provider = ImageProvider(R.drawable.ic_widget_no_tracking),
            contentDescription = null,
            modifier = GlanceModifier.size(14.dp),
            colorFilter = ColorFilter.tint(color),
        )
        Spacer(modifier = GlanceModifier.width(2.dp))
        Text(text = text, style = TextStyle(color = color, fontSize = fontSize), maxLines = 1)
    }
}

/** Passage en retard : icône « retard » (horloge) décorative puis l'heure estimée ; la description du corps dit le retard. */
@Composable
internal fun LateTime(text: String, color: ColorProvider, fontSize: TextUnit, fontWeight: FontWeight) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(
            provider = ImageProvider(R.drawable.ic_widget_late),
            contentDescription = null,
            modifier = GlanceModifier.size((fontSize.value).dp),
            colorFilter = ColorFilter.tint(GlanceTheme.colors.error),
        )
        Spacer(modifier = GlanceModifier.width(3.dp))
        Text(text = text, style = TextStyle(color = color, fontWeight = fontWeight, fontSize = fontSize), maxLines = 1)
    }
}

/** « À l'approche » : icône bus + chevrons (décorative, la description du corps le dit) puis le texte. */
@Composable
internal fun ApproachingTime(text: String, color: ColorProvider, fontSize: TextUnit, fontWeight: FontWeight) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(
            provider = ImageProvider(R.drawable.ic_widget_approaching),
            contentDescription = null,
            modifier = GlanceModifier.size((fontSize.value + 2).dp),
            colorFilter = ColorFilter.tint(color),
        )
        Spacer(modifier = GlanceModifier.width(3.dp))
        Text(text = text, style = TextStyle(color = color, fontWeight = fontWeight, fontSize = fontSize), maxLines = 1)
    }
}

@Composable
internal fun AlertIcon(level: AlertLevel) {
    // La perturbation est un point rouge sur la pastille de ligne ([LineBadgeWidget]), plus un triangle.
    val (icon, tint) = when (level) {
        AlertLevel.None, AlertLevel.Perturbation -> return
        AlertLevel.Information -> R.drawable.ic_widget_info to GlanceTheme.colors.onSurfaceVariant
    }
    Spacer(modifier = GlanceModifier.width(4.dp))
    // Jamais la couleur seule : la forme de l'icône distingue les niveaux, et le texte (« perturbation en cours ») est dans la
    // description du corps, seule cible TalkBack : une description ici serait lue en double.
    Image(
        provider = ImageProvider(icon),
        contentDescription = null,
        modifier = GlanceModifier.size(18.dp),
        colorFilter = ColorFilter.tint(tint),
    )
}

/** Bouton « Actualiser » : cible de 48 dp, indicateur de chargement pendant le travail. */
@Composable
internal fun RefreshButton(description: String, refreshing: Boolean, fullHeight: Boolean = false, zoneHeight: Dp? = null) {
    // [fullHeight] : cible sur toute la hauteur de la ligne (liste). [zoneHeight] : cible de cette hauteur, icône en bas de la zone
    // (compact : au bout de la ligne « arrêt ➜ direction »).
    Box(
        modifier = (when {
            zoneHeight != null -> GlanceModifier.width(RefreshWidth).height(zoneHeight)
            fullHeight -> GlanceModifier.width(RefreshWidth).fillMaxHeight()
            else -> GlanceModifier.size(48.dp)
        })
            .clickable(actionStartActivity(WidgetActions.refresh(LocalContext.current)))
            .semantics { contentDescription = description },
        contentAlignment = when {
            zoneHeight != null -> Alignment.BottomCenter
            fullHeight -> Alignment.TopCenter
            else -> Alignment.Center
        },
    ) {
        if (refreshing) {
            CircularProgressIndicator(modifier = GlanceModifier.size(24.dp), color = GlanceTheme.colors.primary)
        } else {
            Image(
                provider = ImageProvider(R.drawable.ic_widget_refresh),
                contentDescription = null,
                modifier = GlanceModifier.size(24.dp),
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant),
            )
        }
    }
}
