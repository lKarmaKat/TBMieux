package dev.karmakat.tbmieux.domain

import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * Horloge de l'application : l'horloge système (UTC) tant qu'on ne l'a pas remplacée. Le remplacement ([use]) ne sert qu'aux
 * tests de câblage, qui doivent figer l'heure dans le vrai conteneur (« dans 4 min », trajet actif) ; la production ne l'appelle jamais.
 */
class SwitchableClock : Clock() {
    @Volatile
    private var delegate: Clock = systemUTC()

    fun use(clock: Clock) {
        delegate = clock
    }

    fun reset() {
        delegate = systemUTC()
    }

    override fun getZone(): ZoneId = delegate.zone
    override fun withZone(zone: ZoneId): Clock = delegate.withZone(zone)
    override fun instant(): Instant = delegate.instant()
}
