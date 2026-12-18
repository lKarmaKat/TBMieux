package dev.karmakat.tbmieux.domain

import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/** Cache des passages : l'application (et plus tard les widgets) lit ici, seul [RefreshDepartures] écrit. */
interface DepartureCache {
    /** Arrêts déjà actualisés parmi [stopPointRefs], réémis à chaque écriture. Un arrêt jamais actualisé est absent. */
    fun observe(stopPointRefs: Collection<String>): Flow<List<StopDepartures>>

    /** Remplace atomiquement les passages de l'arrêt et enregistre l'actualisation (même sans passage). */
    suspend fun replaceStop(stopPointRef: String, responseAt: Instant?, fetchedAt: Instant, departures: List<Departure>)

    /** Supprime les passages dont l'heure est antérieure à [before]. */
    suspend fun purgeExpired(before: Instant)

    /** Ne conserve que les données des arrêts donnés. */
    suspend fun retainStops(stopPointRefs: Collection<String>)
}

enum class RefreshFailure {
    /** Pas de réseau, délai dépassé, connexion coupée. */
    Network,

    /** Réponse HTTP d'erreur ou réponse illisible. */
    Server,

    /** Écriture en base impossible. */
    Storage,
}

/** Erreur de récupération des passages déjà classée ; la source ([DepartureSource]) la lève à la place de l'erreur brute. */
class DepartureFetchException(val failure: RefreshFailure, message: String, cause: Throwable? = null) : Exception(message, cause)

data class RefreshResult(
    /** Arrêts actualisés avec succès par cet appel. */
    val succeeded: Set<String>,
    /** Arrêts en échec (leur cache précédent est conservé) et la nature de l'échec. */
    val failed: Map<String, RefreshFailure>,
    /**
     * Arrêts non interrogés : actualisés depuis moins de 15 s, par un appel concurrent pendant l'attente, ou (cas [refreshedByMap])
     * en cours d'actualisation par la carte lors d'un [RefreshDepartures.invoke].
     */
    val skipped: Set<String> = emptySet(),
    /**
     * Sous-ensemble de [skipped] pour [RefreshDepartures.invoke] : quais en cours d'actualisation par la carte ([RefreshDepartures.refreshQuays]),
     * non attendus (le cache est mis à jour par la carte) ; jamais un échec, donc jamais de nouvelle tentative du widget. Un appel dont
     * les quais sont tous `refreshedByMap` ou en échec mêlé n'est donc pas un échec complet (`allFailed` faux). Un échec de la carte
     * n'est jamais repris par le widget avant sa prochaine passe périodique, et la carte ne met pas à jour la couverture des favoris
     * (effet transitoire jusqu'au prochain `invoke`).
     */
    val refreshedByMap: Set<String> = emptySet(),
    /** La purge (arrêts qui ne sont plus favoris, passages échus) a échoué ; les écritures réussies sont conservées. */
    val storageFailure: Boolean = false,
) {
    /** Rien à actualiser (aucun favori ou arrêts demandés inconnus). */
    val isEmpty: Boolean get() = succeeded.isEmpty() && failed.isEmpty() && skipped.isEmpty() && !storageFailure
    val hasFailures: Boolean get() = failed.isNotEmpty() || storageFailure

    /** Tous les arrêts interrogés ont échoué. */
    val allFailed: Boolean get() = succeeded.isEmpty() && skipped.isEmpty() && failed.isNotEmpty()

    /** Nature de l'échec à signaler : réseau en priorité (le plus parlant pour l'utilisateur). */
    val dominantFailure: RefreshFailure?
        get() = failed.values.let { values -> values.firstOrNull { it == RefreshFailure.Network } ?: values.firstOrNull() }
            ?: RefreshFailure.Storage.takeIf { storageFailure }
}

/** Dernière actualisation non réussie à signaler à l'utilisateur ; les dernières données restent affichées. */
data class RefreshProblem(
    val failure: RefreshFailure,
    /** Vrai si d'autres arrêts ont pu être actualisés. */
    val partial: Boolean,
)

/**
 * Actualise les passages de tous les favoris (specs/04 « Mutualisation des requêtes ») :
 * - une seule requête `stop-monitoring` par arrêt physique distinct, toujours SANS `LineRef` (le cache est partagé avec le
 *   volet des arrêts proches, C7 : un quai n'est jamais écrit partiellement) ; `estimated-timetable` n'est demandé que pour
 *   les lignes favorites du quai (environ 2 appels par ligne favorite ; avant C7, un quai à plusieurs lignes favorites partait
 *   sans LineRef pour toutes les lignes de la réponse : le coût est meilleur ou égal). Les retards des autres lignes sont repris
 *   du cache du quai (écrit par la carte ou par un favori) seulement si leur dernière mesure temps réel fraîche, tenue en
 *   mémoire, a au plus 15 min ([mergeCachedDelays]) ; la carte ([refreshQuays]) demande toutes les lignes, sans fusion ;
 * - toutes les lignes et directions du quai sont conservées (passages échus depuis plus de 2 min exclus) : l'autre
 *   direction sert à détecter un favori « sens à vérifier » ; le filtrage par ligne et direction se fait à l'affichage ;
 * - un échec n'affecte que son arrêt (cache précédent conservé) ; les arrêts s'exécutent en parallèle, au plus
 *   [maxParallel] à la fois ; l'annulation de l'appelant annule les requêtes en cours et se propage ;
 * - plafond de charge : un arrêt actualisé depuis moins de [MIN_INTERVAL] est ignoré sauf `force` (geste explicite),
 *   et un arrêt actualisé par un appel concurrent pendant l'attente du verrou n'est jamais redemandé ;
 *   un arrêt n'est ignoré que si ses lignes favorites actuelles ont déjà été récupérées (nouveau favori : requête) ;
 * - chaque arrêt est écrit en une transaction ; les passages échus et les arrêts qui ne sont plus favoris sont purgés
 *   (sauf un quai écrit par la carte, [refreshQuays], épargné 15 min), une panne de purge est signalée
 *   ([RefreshResult.storageFailure]) sans perdre le résultat ;
 * - deux appels simultanés de [invoke] sont exécutés l'un après l'autre ; un quai tenu par [refreshQuays] n'est pas attendu par
 *   [invoke] (il le saute : [RefreshResult.skipped] et [RefreshResult.refreshedByMap]), tandis que [refreshQuays] attend le
 *   verrou d'un quai tenu par [invoke], puis saute s'il vient d'être écrit.
 */
class RefreshDepartures(
    private val source: DepartureSource,
    private val cache: DepartureCache,
    private val favorites: FavoriteRepository,
    private val clock: Clock,
    private val maxParallel: Int = DEFAULT_PARALLELISM,
) {
    private class Success(val generation: Long, val at: Instant)

    private val lock = Mutex()

    /** Verrou de [refreshQuays], distinct de [lock] : écritures transactionnelles par quai, `lastSuccess` concurrent, aucun quai partiel. */
    private val quayLock = Mutex()

    /**
     * Un verrou par quai : « plafond de 15 s + requête réseau + lecture du cache précédent + fusion + écriture » d'un même quai ne se
     * chevauchent jamais, quel que soit le chemin ([invoke] ou [refreshQuays]) ; le second appelant voit alors le succès du premier
     * (`generation`) et saute, sauf [invoke], qui n'attend pas (`tryLock`, voir [RefreshResult.refreshedByMap]). Ordre des verrous, sans cycle : [lock] ou [quayLock], puis le verrou du quai, puis [cacheLock].
     */
    private val quayMutexes = ConcurrentHashMap<String, Mutex>()

    /**
     * Court verrou autour de « enregistrer + replaceStop » et de la purge de [invoke] : une purge ne peut pas effacer un quai que
     * [refreshQuays] est en train d'écrire (son enregistrement dans [recentQuays] précède l'écriture, sous ce verrou).
     */
    private val cacheLock = Mutex()

    /** Quais écrits par [refreshQuays] (volet des arrêts proches) et date de l'écriture : la purge des favoris les épargne 15 min. */
    private val recentQuays = ConcurrentHashMap<String, Instant>()

    /**
     * En mémoire seulement (jamais en base) : par quai, `journeyRef` -> instant de la dernière mesure temps réel FRAÎCHE de la
     * course. Un retard repris du cache ([mergeCachedDelays]) ne renouvelle jamais cette date. Remplacée quai par quai à chaque écriture,
     * vide après un redémarrage (aucun report : la course reste théorique). La date est l'heure locale d'écriture, pas l'âge réel
     * de la source (`estimated-timetable` est mis en cache 60 s côté dépôt). Ni cette table, ni [quayMutexes], ni `lastSuccess` ne
     * sont vidées par une purge du cache (sans effet : sans cache, aucune fusion n'est possible).
     */
    private val measures = ConcurrentHashMap<String, Map<String, Instant>>()

    private fun mutexFor(stop: String): Mutex = quayMutexes.getOrPut(stop) { Mutex() }
    private val generation = AtomicLong()
    private val lastSuccess = ConcurrentHashMap<String, Success>()
    private val _coverage = MutableStateFlow<Map<String, Set<String>>>(emptyMap())

    /**
     * Lignes récupérées avec succès, par arrêt, depuis le lancement de l'application. Un favori dont la ligne n'est pas
     * dans l'ensemble de son arrêt (arrêt déjà en cache pour une autre ligne) n'a encore jamais été interrogé : il ne
     * faut pas y afficher « Aucun passage prévu ». Arrêt absent de la table : couverture inconnue, le cache fait foi.
     */
    val coverage: StateFlow<Map<String, Set<String>>> = _coverage.asStateFlow()

    init {
        require(maxParallel >= 1) { "maxParallel doit être positif" }
    }

    /**
     * @param only restreint l'actualisation à ces arrêts (écran de détail) ; `null` : tous les arrêts favoris.
     * @param force ignore le plafond de 15 s (tirer pour rafraîchir explicite), mais reste sans effet sur un quai tenu par la
     * carte : ce quai est sauté ([RefreshResult.refreshedByMap]), donc le tirer-pour-rafraîchir de E1/E3 est ignoré pour lui.
     */
    suspend operator fun invoke(only: Set<String>? = null, force: Boolean = false): RefreshResult {
        val generationAtCall = generation.get()
        return lock.withLock {
            // Un favori obsolète (arrêt ou ligne disparu du réseau) n'est jamais interrogé : aucune requête réseau pour lui.
            val all = favorites.favorites.first().filter { !it.obsolete }
            val byStop = all.groupBy { it.stopPointRef }
            var storageFailure = false
            try {
                cacheLock.withLock {
                    val limit = clock.instant().minus(MERGED_DELAY_MAX_AGE)
                    recentQuays.entries.removeIf { it.value < limit }
                    cache.retainStops(byStop.keys + recentQuays.keys)
                }
                _coverage.update { it.filterKeys { stop -> stop in byStop } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                storageFailure = true
            }

            val semaphore = Semaphore(maxParallel)
            val skipped = ConcurrentHashMap.newKeySet<String>()
            val byMap = ConcurrentHashMap.newKeySet<String>()
            val targets = byStop.filterKeys { only == null || it in only }
            val outcomes = coroutineScope {
                targets.map { (stop, stopFavorites) ->
                    val lines = stopFavorites.map { it.lineRef }.toSet()
                    async {
                        semaphore.withPermit {
                            // Quai tenu par la carte : on ne l'attend pas (budget du widget), pas de réseau ni d'écriture ici.
                            // Invariant : le verrou d'un quai n'a que deux usagers, `invoke` (sous `lock`, donc jamais deux à la fois)
                            // et `refreshQuays` ; un tryLock raté vient donc de la carte. Un troisième usager rendrait la
                            // classification `refreshedByMap` fausse.
                            val quayMutex = mutexFor(stop)
                            if (!quayMutex.tryLock()) {
                                skipped += stop
                                byMap += stop
                                stop to null
                            } else {
                                try {
                                    if (canSkip(stop, lines, clock.instant(), generationAtCall, force)) {
                                        skipped += stop
                                        stop to null
                                    } else {
                                        stop to refreshStop(stop, lines)
                                    }
                                } finally {
                                    quayMutex.unlock()
                                }
                            }
                        }
                    }
                }.awaitAll()
            }

            try {
                cache.purgeExpired(clock.instant().minus(EXPIRY_GRACE))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                storageFailure = true
            }
            RefreshResult(
                succeeded = outcomes.filter { it.second == null && it.first !in skipped }.map { it.first }.toSet(),
                failed = outcomes.mapNotNull { (stop, failure) -> failure?.let { stop to it } }.toMap(),
                skipped = skipped.toSet(),
                refreshedByMap = byMap.toSet(),
                storageFailure = storageFailure,
            )
        }
    }

    /**
     * Actualise des quais quelconques (volet des arrêts proches, C7), sans lien avec les favoris : toutes les lignes sont
     * conservées, rien n'est purgé hors passages échus, la couverture des favoris n'est pas touchée. Mêmes plafonds que
     * [invoke] (15 s par quai sauf [force], [maxParallel] requêtes à la fois, verrou propre à ce chemin) ; un échec garde le cache du quai. Quais distincts : [invoke] et ce chemin ne s'attendent pas. Quai
     * commun : [invoke] n'attend jamais ce chemin (il saute le quai, [RefreshResult.refreshedByMap]) ; en sens inverse, ce chemin attend
     * le verrou du quai puis saute s'il vient d'être écrit. Un saut parce qu'un favori vient d'écrire le quai ignore [force] : le ↻
     * explicite peut ne pas rafraîchir une ligne non favorite pendant 15 s.
     */
    suspend fun refreshQuays(stopPointRefs: Set<String>, force: Boolean = false): RefreshResult {
        val generationAtCall = generation.get()
        return quayLock.withLock {
            val semaphore = Semaphore(maxParallel)
            val skipped = ConcurrentHashMap.newKeySet<String>()
            // Un quai absent du cache (purgé, ou jamais écrit) n'est jamais ignoré, même actualisé il y a moins de 15 s.
            val present = try {
                cache.observe(stopPointRefs).first().map { it.stopPointRef }.toSet()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Lecture impossible : pas de relance hors plafond, on s'en tient à la règle des 15 s.
                stopPointRefs
            }
            val outcomes = coroutineScope {
                stopPointRefs.map { stop ->
                    async {
                        semaphore.withPermit {
                            mutexFor(stop).withLock {
                                // Actualisé par l'autre chemin pendant l'attente du verrou du quai : on réutilise ce résultat, même si le quai
                                // n'était pas encore dans le cache à la lecture ci-dessus.
                                val concurrent = (lastSuccess[stop]?.generation ?: 0L) > generationAtCall
                                if (concurrent || (stop in present && canSkip(stop, emptySet(), clock.instant(), generationAtCall, force))) {
                                    skipped += stop
                                    stop to null
                                } else {
                                    stop to refreshStop(stop, null)
                                }
                            }
                        }
                    }
                }.awaitAll()
            }
            var storageFailure = false
            try {
                cache.purgeExpired(clock.instant().minus(EXPIRY_GRACE))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                storageFailure = true
            }
            RefreshResult(
                succeeded = outcomes.filter { it.second == null && it.first !in skipped }.map { it.first }.toSet(),
                failed = outcomes.mapNotNull { (stop, failure) -> failure?.let { stop to it } }.toMap(),
                skipped = skipped.toSet(),
                storageFailure = storageFailure,
            )
        }
    }

    private fun canSkip(stop: String, lines: Set<String>, now: Instant, generationAtCall: Long, force: Boolean): Boolean {
        val last = lastSuccess[stop] ?: return false
        if (!_coverage.value[stop].orEmpty().containsAll(lines)) return false
        // Actualisé pendant l'attente du verrou : on réutilise ce résultat plutôt que de redemander.
        if (last.generation > generationAtCall) return true
        return !force && Duration.between(last.at, now) < MIN_INTERVAL
    }

    /**
     * `null` si l'arrêt a été actualisé, sinon la nature de l'échec. Ne capture jamais l'annulation. Appelée sous le verrou du quai.
     * [lineRefs] : lignes favorites couvertes (suivi de couverture), `null` pour un quai de la carte ; un quai est toujours écrit
     * avec TOUTES ses lignes. Favoris : retards (`estimated-timetable`) pour leurs seules lignes ; les autres lignes du quai
     * reprennent un retard mesuré il y a au plus 15 min ([mergeCachedDelays]). Carte : toutes les lignes, aucune fusion.
     */
    private suspend fun refreshStop(stopPointRef: String, lineRefs: Set<String>?): RefreshFailure? {
        val batch = try {
            if (lineRefs != null && source is DelayScopedDepartureSource) source.fetchDelayScoped(stopPointRef, lineRefs) else source.fetch(stopPointRef, null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return classify(e)
        }
        return try {
            val now = clock.instant()
            val canMerge = lineRefs != null && source is DelayScopedDepartureSource
            // Lecture impossible du cache précédent : écriture sans fusion, l'actualisation n'échoue pas.
            val previous = if (canMerge) {
                try {
                    cache.observe(setOf(stopPointRef)).first().firstOrNull()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            } else {
                null
            }
            val oldMeasures = measures[stopPointRef].orEmpty()
            val merged = if (canMerge) mergeCachedDelays(batch.departures, previous, lineRefs!!, now, oldMeasures) else batch.departures
            val carried = merged.indices.filter { batch.departures[it].expectedAt == null && merged[it].expectedAt != null }.toSet()
            // Un retard repris dont stop-monitoring annonce encore la course n'est pas écarté ; le reste suit la marge de 2 min.
            val useful = merged.filterIndexed { index, departure ->
                index in carried || (departure.expectedAt ?: departure.aimedAt)?.let { it >= now.minus(EXPIRY_GRACE) } == true
            }
            val usefulCarried = merged.filterIndexed { index, _ -> index in carried }.mapNotNull { it.journeyRef }.toSet()
            val newMeasures = HashMap<String, Instant>()
            for (d in useful) {
                val ref = d.journeyRef ?: continue
                if (d.expectedAt == null) continue
                newMeasures[ref] = if (ref in usefulCarried) oldMeasures.getValue(ref) else now
            }
            cacheLock.withLock {
                if (lineRefs == null) recentQuays[stopPointRef] = now
                cache.replaceStop(stopPointRef, batch.responseAt, now, useful)
                measures[stopPointRef] = newMeasures
            }
            lastSuccess[stopPointRef] = Success(generation.incrementAndGet(), now)
            if (lineRefs != null) _coverage.update { it + (stopPointRef to lineRefs) }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RefreshFailure.Storage
        }
    }

    private fun classify(e: Exception): RefreshFailure = when (e) {
        is DepartureFetchException -> e.failure
        is IOException -> RefreshFailure.Network
        else -> RefreshFailure.Server
    }

    companion object {
        const val DEFAULT_PARALLELISM = 3

        /** Un passage reste en cache jusqu'à 2 min après son heure (marge d'affichage, puis purge). */
        val EXPIRY_GRACE: Duration = Duration.ofMinutes(2)

        /** Plafond de charge : pas deux requêtes pour le même arrêt à moins de 15 s d'intervalle (hors `force`). */
        val MIN_INTERVAL: Duration = Duration.ofSeconds(15)
    }
}
