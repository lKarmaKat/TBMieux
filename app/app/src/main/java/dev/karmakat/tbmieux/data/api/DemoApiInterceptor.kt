package dev.karmakat.tbmieux.data.api

import android.content.Context
import java.io.IOException
import java.time.Clock
import java.time.Instant
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/** Réglage du mode démo (build debug seulement) : un simple drapeau lu à chaque requête, effet immédiat. */
class DemoMode(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY, false)
        set(value) = prefs.edit().putBoolean(KEY, value).apply()

    private companion object {
        const val PREFS = "tbmieux_debug"
        const val KEY = "demo_mode"
    }
}

/**
 * Mode démo hors ligne (build debug) : tant qu'il est actif, les appels à l'API SIRI Lite sont servis par les réponses
 * d'exemple de `specs/exemples` (assets `demo/`), sans aucun accès réseau ; le téléchargement du GTFS statique est refusé
 * (l'extrait embarqué sert alors de repli), de même que les positions des bus (aucun exemple : elles sont indisponibles). Les horodatages des exemples sont décalés pour que « maintenant » corresponde
 * à l'instant de la requête (sinon les passages seraient échus et les données jugées trop anciennes).
 */
class DemoApiInterceptor(
    private val enabled: () -> Boolean,
    private val readAsset: (String) -> ByteArray?,
    private val clock: Clock = Clock.systemUTC(),
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!enabled()) return chain.proceed(request)
        val path = request.url.encodedPath
        val name = path.substringAfterLast('/')
        if (name !in FILES) return fail(request, 404, "Mode démo : ressource non disponible hors ligne")
        val raw = readAsset("demo/$name") ?: throw IOException("Mode démo : exemple $name introuvable")
        var text = String(raw, Charsets.UTF_8)
        // L'exemple de passages est celui de l'arrêt 279 : il sert n'importe quel arrêt demandé.
        request.url.queryParameter("MonitoringRef")?.let { text = text.replace(SAMPLE_STOP, it) }
        val body = shiftTimestamps(text, clock.instant())
        return Response.Builder()
            .request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK (démo)")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }

    private fun fail(request: okhttp3.Request, code: Int, message: String) = Response.Builder()
        .request(request).protocol(Protocol.HTTP_1_1).code(code).message(message)
        .body("".toResponseBody("text/plain".toMediaType()))
        .build()

    companion object {
        val FILES = setOf(
            "lines-discovery.json", "stoppoints-discovery.json", "stop-monitoring.json",
            "general-message.json", "estimated-timetable.json",
        )
        private const val SAMPLE_STOP = "bordeaux:StopPoint:BP:279:LOC"
        private val TIMESTAMP = Regex("\"(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2})Z\"")

        /** Décale tous les horodatages ISO du document pour que le premier (`ResponseTimestamp`) devienne [now]. */
        fun shiftTimestamps(json: String, now: Instant): String {
            val first = TIMESTAMP.find(json) ?: return json
            val reference = Instant.parse(first.groupValues[1] + "Z")
            val delta = now.epochSecond - reference.epochSecond
            return TIMESTAMP.replace(json) {
                val t = Instant.parse(it.groupValues[1] + "Z").plusSeconds(delta)
                "\"${t.toString().substringBefore('.').removeSuffix("Z")}Z\""
            }
        }
    }
}
