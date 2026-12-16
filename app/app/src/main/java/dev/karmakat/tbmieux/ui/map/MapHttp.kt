package dev.karmakat.tbmieux.ui.map

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

/** Dernier problème réseau de la carte (style, tuiles, polices), pour l'afficher quand le fond est indisponible. Aucune donnée personnelle. */
object MapDiagnostics {
    @Volatile
    var lastIssue: String? = null
        private set

    fun record(issue: String) {
        lastIssue = issue
    }

    fun clear() {
        lastIssue = null
    }
}

/** Client HTTP de la carte : User-Agent propre (politique d'usage d'OpenFreeMap / OSM) et relevé des échecs dans [MapDiagnostics]. */
internal object MapHttp {
    fun newClient(userAgent: String = "TBMieux/${dev.karmakat.tbmieux.BuildConfig.VERSION_NAME} (Android)"): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder().header("User-Agent", userAgent).build()
                try {
                    val response = chain.proceed(request)
                    // 404 : tuile absente (mer, hors couverture), normal ; 304 : cache.
                    if (!response.isSuccessful && response.code != 404 && response.code != 304) {
                        MapDiagnostics.record("${request.url.host} : HTTP ${response.code}")
                    }
                    response
                } catch (e: IOException) {
                    MapDiagnostics.record("${request.url.host} : ${describe(e)}")
                    throw e
                }
            }
            .build()

    /** Texte de la réponse ; lève [IOException] si le HTTP n'est pas un succès. */
    fun fetchText(client: OkHttpClient, url: String): String =
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body?.string()?.takeIf { it.isNotBlank() } ?: throw IOException("réponse vide")
        }

    fun describe(e: Throwable): String = "${e.javaClass.simpleName}${e.message?.let { " : ${it.take(120)}" } ?: ""}"
}

/**
 * Ordre de démarrage de MapLibre. `HttpRequestImpl` (bibliothèque) lit le contexte d'application dans son initialiseur statique :
 * toucher le client HTTP avant `MapLibre.getInstance` fait échouer cet initialiseur (puis `NoClassDefFoundError` à chaque essai suivant).
 * La bibliothèque doit donc être initialisée AVANT toute configuration HTTP.
 */
internal object MapBootstrap {
    fun start(initLibrary: () -> Unit, configureHttp: () -> Unit) {
        initLibrary()
        configureHttp()
    }
}
