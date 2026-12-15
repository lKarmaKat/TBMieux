package dev.karmakat.tbmieux.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * @property spokenLabel libellé d'accessibilité quand [label] est générique (« Aller », « Retour » : destination inconnue) ;
 * `null` quand [label] est une vraie destination, que TalkBack lit telle quelle.
 */
data class DirectionOption(val directionRef: String, val label: String, val spokenLabel: String? = null)

/**
 * Directions proposées pour un (arrêt, ligne).
 * @property confirmed vrai si elles viennent de passages observés ; faux si la direction n'a pas pu être
 * confirmée (aucun passage, erreur réseau, délai dépassé) et que les directions sont celles de la ligne.
 */
data class DirectionProposal(val options: List<DirectionOption>, val confirmed: Boolean)

/**
 * Règle de libellé de direction (specs/04) :
 * 1. `DirectionName` d'une visite stop-monitoring pour (ligne, direction) ;
 * 2. `Destinations` de lines-discovery ;
 * 3. libellé générique ([genericLabel]) : « Aller » (direction 0), « Retour » (direction 1), « Sens N » pour une autre valeur.
 * Les `DirectionName` observés restent toujours prioritaires.
 */
fun resolveDirectionLabel(
    lineRef: String,
    directionRef: String,
    departures: List<Departure>,
    knownDirections: List<LineDirection>,
    genericLabel: (String) -> String,
): String =
    departures.firstNotNullOfOrNull {
        if (it.lineRef == lineRef && it.directionRef == directionRef) it.directionName?.takeIf(String::isNotBlank) else null
    }
        ?: knownDirections.firstOrNull { it.directionRef == directionRef && it.label.isNotBlank() }?.label
        ?: genericLabel(directionRef)

class DirectionResolver(
    private val departureSource: DepartureSource,
    private val catalog: StopCatalog,
    private val genericLabel: (String) -> String,
    private val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    /** Lecture vocale du libellé générique (« sens aller, destination inconnue »). */
    private val genericSpoken: (String) -> String = genericLabel,
) {
    /**
     * Appel réseau à l'étape de choix. Timeout, erreurs réseau et erreurs du catalogue : repli silencieux
     * sur les directions connues de la ligne, avec `confirmed = false`. « Aller » / « Retour » n'est proposé
     * que si la ligne n'a aucune destination connue.
     */
    suspend fun propose(stopPointRef: String, lineRef: String): DirectionProposal {
        val known = try {
            catalog.knownDirections(lineRef)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        val departures = try {
            withTimeout(timeoutMillis) { departureSource.fetch(stopPointRef, lineRef).departures }
        } catch (e: TimeoutCancellationException) {
            emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        val observed = departures.filter { it.lineRef == lineRef }.map { it.directionRef }.distinct().sorted()
        if (observed.isNotEmpty()) {
            return DirectionProposal(
                options = observed.map { ref ->
                    option(ref, resolveDirectionLabel(lineRef, ref, departures, known, genericLabel))
                },
                confirmed = true,
            )
        }
        val knownRefs = known.map { it.directionRef }.distinct().sorted()
        val fallbackRefs = knownRefs.ifEmpty { listOf("0", "1") }
        return DirectionProposal(
            options = fallbackRefs.map { ref ->
                option(ref, resolveDirectionLabel(lineRef, ref, emptyList(), known, genericLabel))
            },
            confirmed = false,
        )
    }

    /**
     * Directions proposées pour une ligne seule (voie « par ligne » de E2), sans appel réseau : libellés de destination de
     * lines-discovery, complétés par les deux sens « 0 » et « 1 » (74 lignes sur 202 n'ont aucune destination, 11 une seule),
     * dont le libellé inconnu est générique (« Aller » / « Retour »). L'étape suivante, par arrêt, confirme les sens réellement observés.
     */
    suspend fun optionsForLine(lineRef: String): List<DirectionOption> {
        val known = try {
            catalog.knownDirections(lineRef)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        val refs = (known.map { it.directionRef } + listOf("0", "1")).distinct().sorted()
        return refs.map { ref -> option(ref, resolveDirectionLabel(lineRef, ref, emptyList(), known, genericLabel)) }
    }

    private fun option(ref: String, label: String) =
        DirectionOption(ref, label, spokenLabel = if (label == genericLabel(ref)) genericSpoken(ref) else null)

    companion object {
        const val DEFAULT_TIMEOUT_MILLIS = 8_000L
    }
}
