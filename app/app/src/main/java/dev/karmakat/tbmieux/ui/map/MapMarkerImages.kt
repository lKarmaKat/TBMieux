package dev.karmakat.tbmieux.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import dev.karmakat.tbmieux.R
import dev.karmakat.tbmieux.domain.TramBadge

/**
 * Images des marqueurs de la carte, dessinées en bitmap (aucune police du style nécessaire : elles restent visibles sur le fond de
 * repli). Sans effet de bord : utilisables hors du thread principal.
 */
internal object MapMarkerImages {
    const val BUS_STOP = "stop-bus"
    const val VEHICLE_BUS = "vehicle-bus"
    const val VEHICLE_TRAM = "vehicle-tram"

    /** Bleu cyan du marqueur d'arrêt de bus (identique pour toutes les lignes). */
    private const val CYAN = 0xFF00B1EB.toInt()

    fun tramName(trams: List<TramBadge>): String = "stop-tram-" + trams.joinToString("-") { "${it.code}:${it.color}" }

    private fun bitmap(context: Context, widthDp: Float, heightDp: Float, draw: Canvas.(Float) -> Unit): Bitmap {
        val metrics = context.resources.displayMetrics
        val bitmap = Bitmap.createBitmap((widthDp * metrics.density).toInt(), (heightDp * metrics.density).toInt(), Bitmap.Config.ARGB_8888)
        bitmap.density = metrics.densityDpi
        Canvas(bitmap).draw(metrics.density)
        return bitmap
    }

    private fun fill(argb: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = argb }

    private fun textPaint(size: Float) = fill(Color.WHITE).apply {
        textSize = size
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    private fun Canvas.centeredText(text: String, x: Float, y: Float, paint: Paint) =
        drawText(text, x, y - (paint.ascent() + paint.descent()) / 2f, paint)

    private fun Canvas.icon(context: Context, res: Int, centerX: Float, centerY: Float, size: Float) {
        val drawable = checkNotNull(context.getDrawable(res))
        val half = size / 2f
        drawable.setBounds((centerX - half).toInt(), (centerY - half).toInt(), (centerX + half).toInt(), (centerY + half).toInt())
        drawable.draw(this)
    }

    /** Un rond par ligne de tram, côte à côte, liseré blanc. */
    fun tram(context: Context, trams: List<TramBadge>): Bitmap = bitmap(context, 22f * trams.size, 22f) { d ->
        trams.forEachIndexed { i, tram ->
            val cx = (11f + 22f * i) * d
            drawCircle(cx, 11f * d, 11f * d, fill(Color.WHITE))
            drawCircle(cx, 11f * d, 10f * d, fill(tram.color))
            centeredText(tram.code, cx, 11f * d, textPaint(13f * d))
        }
    }

    /** Petit carré arrondi cyan avec un bus, sans numéro. */
    fun busStop(context: Context): Bitmap = bitmap(context, 18f, 18f) { d ->
        drawRoundRect(RectF(0f, 0f, 18f * d, 18f * d), 4f * d, 4f * d, fill(Color.WHITE))
        drawRoundRect(RectF(d, d, 17f * d, 17f * d), 3f * d, 3f * d, fill(CYAN))
        icon(context, R.drawable.ic_mode_bus, 9f * d, 9f * d, 13f * d)
    }

    /** Pictogramme du mode, posé sur le disque du véhicule. */
    fun vehicle(context: Context, tram: Boolean): Bitmap = bitmap(context, 18f, 18f) { d ->
        icon(context, if (tram) R.drawable.ic_mode_tram else R.drawable.ic_mode_bus, 9f * d, 9f * d, 18f * d)
    }

    /** Bulle à la couleur de la ligne, nom de l'arrêt en blanc. */
    fun bubble(context: Context, text: String, color: Int): Bitmap {
        val density = context.resources.displayMetrics.density
        val paint = textPaint(13f * density)
        val widthDp = paint.measureText(text) / density + 20f
        return bitmap(context, widthDp, 26f) { d ->
            drawRoundRect(RectF(0f, 0f, width.toFloat(), 26f * d), 13f * d, 13f * d, fill(color))
            centeredText(text, width / 2f, 13f * d, paint)
        }
    }
}
