package dev.karmakat.tbmieux.domain

import java.time.Instant

data class Line(
    val lineRef: String,
    val code: String,
    val name: String,
    /** Peut être vide : 74 lignes sur 202 n'ont aucune destination dans lines-discovery. */
    val directions: List<LineDirection>,
)

data class LineDirection(
    val lineRef: String,
    val directionRef: String,
    val label: String,
)

data class StopArea(
    val areaRef: String,
    val name: String,
)

data class StopPoint(
    val stopPointRef: String,
    /** `null` pour un arrêt sans zone et sans ligne (non cherchable). */
    val areaRef: String?,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val lineRefs: List<String>,
)

data class Departure(
    val lineRef: String,
    val directionRef: String,
    val directionName: String?,
    val journeyRef: String?,
    /** Heure prévue (temps réel) ; `null` si la course n'est pas suivie en temps réel. */
    val expectedAt: Instant?,
    /** Heure théorique. */
    val aimedAt: Instant?,
    /** Terminus de cette course (SIRI `DestinationName`) ; non gardé en cache : `null` pour un passage relu de la base. */
    val destinationName: String? = null,
)

/** Résultat d'un appel stop-monitoring : passages triés + horodatage de la réponse (âge de la donnée). */
data class DepartureBatch(
    val stopPointRef: String,
    val responseAt: Instant?,
    val departures: List<Departure>,
)

enum class AlertChannel { Perturbation, Information }

/**
 * Message du réseau pour **une** ligne (un message qui concerne plusieurs lignes donne plusieurs [Alert] de même [id]).
 * Les textes sont déjà nettoyés (voir [cleanAlertText]).
 */
data class Alert(
    val id: String,
    val version: Long,
    val channel: AlertChannel,
    val lineRef: String,
    val shortText: String?,
    val longText: String?,
    /** `null` : fin de validité inconnue (champ absent). */
    val validUntil: Instant?,
)

/** Résultat d'un appel general-message : tous les messages du réseau (un par couple message/ligne) + horodatage de la réponse. */
data class AlertBatch(
    val responseAt: Instant,
    val alerts: List<Alert>,
    /**
     * Livraison `Status: false` sans aucun message, sans condition d'erreur : indiscernable d'une panne. La source ne
     * l'accepte qu'à la deuxième réponse de ce type consécutive.
     */
    val unconfirmedEmpty: Boolean = false,
)

/** Contenu des référentiels d'arrêts, prêt à être inséré en base. */
data class StopsReferentiel(
    val areas: List<StopArea>,
    val stopPoints: List<StopPoint>,
)
