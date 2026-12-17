package dev.karmakat.tbmieux.screenshots

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.unit.DpSize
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
            GlanceRemoteViews().compose(context, size) { WidgetContent(models) }.remoteViews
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

    // Moyen et grand (liste) : les lignes d'un LazyColumn passent par un service d'adaptateur que Robolectric ne lance pas ; la capture
    // serait un en-tête vide, trompeur. À juger sur le téléphone (voir specs/06, section Captures).
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-port-notnight-xxhdpi")
class WidgetScreenshotsLight : WidgetScreenshotBase("light")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-port-night-xxhdpi")
class WidgetScreenshotsDark : WidgetScreenshotBase("dark")
