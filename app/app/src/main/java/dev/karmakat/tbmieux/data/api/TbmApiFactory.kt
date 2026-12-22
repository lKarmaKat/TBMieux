package dev.karmakat.tbmieux.data.api

import dev.karmakat.tbmieux.data.api.dto.StopPointsDiscoveryResponse
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.decodeFromStream
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

const val TBM_BASE_URL = "https://bdx.mecatran.com/utw/ws/siri/2.0/bordeaux/"

/** Clé d'accès open data publique (documentation TBM) : aucun secret. */
const val TBM_ACCOUNT_KEY = "opendata-bordeaux-metropole-flux-gtfs-rt"

/**
 * Ajoute `AccountKey`, `Accept` et `User-Agent` à chaque requête SIRI. Les flux `gtfsfeed` (protobuf, clé dans leur URL)
 * ne reçoivent que le `User-Agent`.
 */
class TbmRequestInterceptor(
    private val userAgent: String,
    private val accountKey: String = TBM_ACCOUNT_KEY,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val builder = original.newBuilder().header("User-Agent", userAgent)
        if ("gtfsfeed" !in original.url.pathSegments) {
            builder.url(original.url.newBuilder().addQueryParameter("AccountKey", accountKey).build())
                .header("Accept", "application/json")
        }
        val request = builder.build()
        return chain.proceed(request)
    }
}

/**
 * Une seule nouvelle tentative, après une courte attente, sur erreur d'entrée/sortie
 * ou réponse 5xx. Les autres statuts (4xx) sont renvoyés tels quels.
 */
class SingleRetryInterceptor(
    private val delayMillis: Long = 500,
    private val sleeper: (Long) -> Unit = { Thread.sleep(it) },
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val first = try {
            chain.proceed(request).also { if (it.code < 500) return it }
        } catch (e: IOException) {
            if (chain.call().isCanceled()) throw e
            null
        }
        first?.close()
        sleeper(delayMillis)
        return chain.proceed(request)
    }
}

object TbmApiFactory {

    fun createOkHttpClient(
        userAgent: String,
        retryDelayMillis: Long = 500,
        sleeper: (Long) -> Unit = { Thread.sleep(it) },
    ): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .addInterceptor(TbmRequestInterceptor(userAgent))
        .addInterceptor(SingleRetryInterceptor(retryDelayMillis, sleeper))
        .build()

    /**
     * Client du GTFS statique (~23 Mo) : User-Agent propre, sans l'en-tête `Accept: application/json` ni le paramètre
     * `AccountKey` de l'API SIRI Lite (la clé du GTFS est déjà dans son URL), délais adaptés au téléchargement.
     */
    fun createGtfsOkHttpClient(userAgent: String): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.MINUTES)
        .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build()) }
        .build()

    fun createApi(
        client: OkHttpClient,
        baseUrl: HttpUrl = TBM_BASE_URL.toHttpUrl(),
    ): TbmApi = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(TbmJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(TbmApi::class.java)

    /** Positions des bus : même client (délais, nouvelle tentative, mode démo), réponse protobuf brute. */
    fun createVehiclePositionsApi(
        client: OkHttpClient,
        baseUrl: HttpUrl = TBM_BASE_URL.toHttpUrl(),
    ): VehiclePositionsApi = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .build()
        .create(VehiclePositionsApi::class.java)
}

/** Décode en flux le corps de `stoppoints-discovery` et le referme. */
@OptIn(ExperimentalSerializationApi::class)
fun decodeStopPointsDiscovery(body: ResponseBody): StopPointsDiscoveryResponse =
    body.use { TbmJson.decodeFromStream<StopPointsDiscoveryResponse>(it.byteStream()) }
