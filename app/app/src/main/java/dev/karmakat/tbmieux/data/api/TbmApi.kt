package dev.karmakat.tbmieux.data.api

import dev.karmakat.tbmieux.data.api.dto.GeneralMessageResponse
import dev.karmakat.tbmieux.data.api.dto.LinesDiscoveryResponse
import dev.karmakat.tbmieux.data.api.dto.StopMonitoringResponse
import okhttp3.ResponseBody
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.Streaming

/** API SIRI Lite de TBM (Bordeaux Métropole). La clé `AccountKey` est ajoutée par un intercepteur. */
interface TbmApi {

    @GET("lines-discovery.json")
    suspend fun linesDiscovery(): LinesDiscoveryResponse

    /**
     * Fichier volumineux (~1,4 Mo) : corps renvoyé brut en flux, à décoder avec
     * [decodeStopPointsDiscovery] pour ne jamais le charger entièrement en `String`.
     */
    @Streaming
    @GET("stoppoints-discovery.json")
    suspend fun stopPointsDiscovery(): ResponseBody

    @GET("stop-monitoring.json")
    suspend fun stopMonitoring(
        @Query("MonitoringRef") monitoringRef: String,
        @Query("LineRef") lineRef: String? = null,
    ): StopMonitoringResponse

    @GET("general-message.json")
    suspend fun generalMessage(): GeneralMessageResponse
}
