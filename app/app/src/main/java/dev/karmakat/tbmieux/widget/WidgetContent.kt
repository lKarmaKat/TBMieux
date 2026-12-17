package dev.karmakat.tbmieux.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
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
 * Tailles déclarées à `SizeMode.Responsive` : Glance choisit la plus grande qui tient dans l'espace disponible.
 * Objectifs de conception (specs/03), à ajuster sur appareil réel ; les valeurs suivent la grille usuelle des lanceurs
 * (n cellules ≈ 70n − 30 dp) avec une marge : 3×2 donne ~180×110 dp, 4×3 ~250×180 dp.
 */
object WidgetSizes {
    val CompactNarrow = DpSize(110.dp, 40.dp)

    /** Assez large pour « màj HH:mm » à côté du passage. */
    val CompactWide = DpSize(180.dp, 40.dp)

    /** Moyen (3×2, 4×2) : une liste de favoris avec deux passages chacun. */
    val Medium = DpSize(180.dp, 100.dp)

    /** Grand (4×3 et plus) : lignes plus hautes, titre de l'application. */
    val Large = DpSize(250.dp, 180.dp)

    val ALL = setOf(CompactNarrow, CompactWide, Medium, Large)

    /** Variante de mise en page pour la taille [size] fournie par Glance (la plus grande taille déclarée qui tient). */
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
            ListLayout(models.list, large = variant == WidgetVariant.Large, staticRows = staticRows)
        }
    }
}

/** Intent du corps du widget : détail du favori, ou configuration quand il n'y a aucun favori. */
fun bodyIntent(context: Context, model: WidgetUiModel): Intent = when (val target = model.target) {
    is WidgetTarget.Favorite -> WidgetIntents.openFavorite(context, target.favoriteId)
    WidgetTarget.Configure -> WidgetIntents.configure(context, model.appWidgetId)
}

@Composable
private fun CompactLayout(model: WidgetUiModel, bodyIntent: Intent) {
    val colors = GlanceTheme.colors
    val textColor: ColorProvider = if (model.dimmed) colors.onSurfaceVariant else colors.onSurface
    val secondaryColor: ColorProvider = colors.onSurfaceVariant
    val showUpdated = model.updatedText != null && (model.updatedRequired || LocalSize.current.width >= WidgetSizes.CompactWide.width)

    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(colors.widgetBackground)
            .cornerRadius(16.dp)
            .padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Corps cliquable (une seule cible TalkBack décrite en entier) ; le bouton est un frère, jamais un enfant.
        Row(
            modifier = GlanceModifier
                .defaultWeight()
                .fillMaxHeight()
                .clickable(actionStartActivity(bodyIntent))
                .semantics { contentDescription = model.bodyDescription },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            model.lineCode?.let { code ->
                LineBadgeWidget(code, fontSize = 16.sp, alertDot = model.alert == AlertLevel.Perturbation)
                Spacer(modifier = GlanceModifier.width(8.dp))
            }
            Column(modifier = GlanceModifier.defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                model.stopName?.let { stop ->
                    Text(text = stop, style = TextStyle(color = secondaryColor, fontSize = 12.sp), maxLines = 1)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (model.primaryTheoretical) {
                        TheoreticalTime(model.primaryText, colors.onSurfaceVariant, 18.sp)
                    } else if (model.primaryApproaching) {
                        ApproachingTime(model.primaryText, textColor, 20.sp, FontWeight.Bold)
                    } else if (model.primaryLate) {
                        LateTime(model.primaryText, textColor, 20.sp, FontWeight.Bold)
                    } else {
                        Text(
                            text = model.primaryText,
                            style = TextStyle(
                                color = textColor,
                                fontWeight = if (model.isDeparture) FontWeight.Bold else FontWeight.Medium,
                                fontSize = if (model.isDeparture) 20.sp else 14.sp,
                            ),
                            maxLines = if (model.isDeparture) 1 else 2,
                        )
                    }
                    AlertIcon(model.alert)
                }
                if (showUpdated) {
                    Text(text = checkNotNull(model.updatedText), style = TextStyle(color = secondaryColor, fontSize = 12.sp), maxLines = 1)
                }
            }
        }
        RefreshButton(model.refreshDescription, model.refreshing)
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
internal fun RefreshButton(description: String, refreshing: Boolean) {
    Box(
        modifier = GlanceModifier
            .size(48.dp)
            .clickable(actionStartActivity(WidgetActions.refresh(LocalContext.current)))
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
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
