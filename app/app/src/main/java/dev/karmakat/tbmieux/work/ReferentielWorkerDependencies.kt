package dev.karmakat.tbmieux.work

/** Mise à jour des référentiels, vue minimale pour le worker (substituable en test). */
fun interface ReferentielRefresher {
    suspend fun refresh()
}

/** Dépendances du [ReferentielWorker]. */
interface ReferentielWorkerDependencies {
    val referentielRefresher: ReferentielRefresher
}

/** À implémenter par la classe `Application` : évite un cast vers une classe concrète dans le worker. */
interface ReferentielWorkerDependenciesProvider {
    val referentielWorkerDependencies: ReferentielWorkerDependencies
}
