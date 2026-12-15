package dev.karmakat.tbmieux.domain

/** Source des passages (stop-monitoring) ; peut lever une exception en cas d'erreur réseau. */
fun interface DepartureSource {
    suspend fun fetch(stopPointRef: String, lineRef: String?): DepartureBatch
}
