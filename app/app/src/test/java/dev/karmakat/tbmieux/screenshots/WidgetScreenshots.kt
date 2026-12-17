package dev.karmakat.tbmieux.screenshots

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import dev.karmakat.tbmieux.domain.AlertLevel
import dev.karmakat.tbmieux.domain.WidgetState
import dev.karmakat.tbmieux.widget.WidgetContent
import dev.karmakat.tbmieux.widget.WidgetModels
import dev.karmakat.tbmieux.widget.WidgetSizes
import dev.karmakat.tbmieux.widget.WidgetTestData.data
import dev.karmakat.tbmieux.widget.WidgetTestData.favorite
import dev.karmakat.tbmieux.widget.WidgetUiModelFactory
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Captures des widgets : la composition Glance est convertie en `RemoteViews`, gonflée comme le ferait le lanceur, posée sur un fond
 * uni (le papier peint du lanceur est inconnu) et photographiée. Formats compacts seulement (voir la note sur les listes plus bas).
 */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
abstract class WidgetScreenshotBase(private val theme: String) {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val factory = WidgetUiModelFactory(context.resources)

    private val manege = data(ageSeconds = 30, inMinutes = 4, thenInMinutes = 12)
    private val gare = data(
        ageSeconds = 30, inMinutes = 2, alert = AlertLevel.Perturbation,
        favorite = favorite(AlertLevel.Perturbation, id = 44, line = "A", stop = "Gare", direction = "MÉRIGNAC"),
    )

    private fun models(vararg states: WidgetState): WidgetModels = factory.createModels(7, states.toList(), refreshing = false)

    private fun capture(name: String, size: DpSize, models: WidgetModels) {
        val remote = runBlocking {
            GlanceRemoteViews().compose(context, size) { WidgetContent(models, staticRows = true) }.remoteViews
        }
        val density = context.resources.displayMetrics.density
        val w = (size.width.value * density).toInt()
        val h = (size.height.value * density).toInt()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity).apply {
            setBackgroundColor(if (theme == "dark") Color.rgb(0x2B, 0x2F, 0x36) else Color.rgb(0xCF, 0xD8, 0xDC))
            addView(remote.apply(activity, this), FrameLayout.LayoutParams(w, h))
        }
        activity.setContentView(host, ViewGroup.LayoutParams(w, h))
        host.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        host.layout(0, 0, w, h)
        host.captureRoboImage(ScreenshotSupport.path("widget-$name", theme))
    }

    @Test
    fun compact() = capture("1-compact", WidgetSizes.CompactNarrow, models(manege))

    @Test
    fun compactLarge() = capture("2-compact-large", WidgetSizes.CompactWide, models(manege))

    @Test
    fun compactAlerte() = capture("3-compact-alerte", WidgetSizes.CompactWide, models(gare))

    @Test
    fun compactHaut() = capture("7-compact-haut", DpSize(200.dp, 90.dp), models(manege))

    // Moyen et grand : `staticRows` remplace le LazyColumn (service d'adaptateur absent sous Robolectric) par une colonne des mêmes lignes.
    private val lignes = arrayOf(
        manege,
        data(ageSeconds = 30, inMinutes = 7, thenInMinutes = 15, favorite = favorite(id = 43, line = "A", stop = "Gare Saint-Jean", direction = "LE HAILLAN ROCHER DE PALMER")),
        gare,
        data(ageSeconds = 30, inMinutes = 90, realTime = false, favorite = favorite(id = 46, line = "B", stop = "Peixotto", direction = "FLOIRAC")),
        data(ageSeconds = 30, inMinutes = 1, late = 3, favorite = favorite(id = 45, line = "36", stop = "Quinconces", direction = "MÉRIGNAC SOLEIL")),
    )

    @Test
    fun moyen() = capture("4-moyen", WidgetSizes.Medium, models(*lignes.take(2).toTypedArray()))

    @Test
    fun grand() = capture("5-grand", WidgetSizes.Large, models(*lignes))

    @Test
    fun grandHeure() = capture("6-grand-theorique", WidgetSizes.Large, models(lignes[3], lignes[0]))
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-port-notnight-xxhdpi")
class WidgetScreenshotsLight : WidgetScreenshotBase("light")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi")
class WidgetScreenshotsDark : WidgetScreenshotBase("dark")
