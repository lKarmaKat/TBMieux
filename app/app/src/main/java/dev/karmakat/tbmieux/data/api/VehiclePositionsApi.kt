package dev.karmakat.tbmieux.data.api

import okhttp3.ResponseBody
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * GTFS-Realtime `VehiclePositions` (protobuf, ~70 Ko, tout le réseau). Hors de l'API SIRI Lite : le chemin remonte de
 * [TBM_BASE_URL] jusqu'à `/utw/ws/`.
 */
interface VehiclePositionsApi {

    @GET("../../../gtfsfeed/vehicles/bordeaux")
    suspend fun vehiclePositions(@Query("apiKey") apiKey: String = TBM_ACCOUNT_KEY): ResponseBody
}
