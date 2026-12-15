package dev.karmakat.tbmieux.domain

/** Source des horaires de course (estimated-timetable) par couple ligne + sens ; lève [TimetableFetchException] en cas d'échec. */
fun interface TimetableSource {
    suspend fun timetable(lineRef: String, directionRef: String): EstimatedTimetable
}

/** Échec de récupération d'un horaire, déjà classé (réseau / serveur). */
class TimetableFetchException(val failure: RefreshFailure, message: String, cause: Throwable? = null) : Exception(message, cause)
