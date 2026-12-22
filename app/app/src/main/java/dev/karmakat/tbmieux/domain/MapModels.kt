package dev.karmakat.tbmieux.domain

import java.time.Instant

/** Arrêt physique affichable sur la carte : desservi par au moins une ligne. */
data class MapStop(
    val stopPointRef: String,
    val areaRef: String?,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val lines: List<LineSummary>,
) {
    val position: GeoPoint get() = GeoPoint(latitude, longitude)
}

/** Constantes de la carte (specs/09 §3.2 ; valeurs de conception à ajuster sur appareil). */
object MapDefaults {
    /** Mérignac (centre) : centre de repli sans « dernier arrêt vu » (et avant toute « Ma position », C3). */
    val MERIGNAC = GeoPoint(44.8386, -0.6465)

    /** Zoom initial : un quartier. */
    const val DEFAULT_ZOOM = 14.5

    /** Sous ce zoom, aucun arrêt individuel n'est dessiné : la carte n'affiche que des groupes à chiffres (D4), sans pastille. */
    const val MIN_STOP_ZOOM = 14.0

    /** Dernier zoom regroupé en amas : à partir de [MIN_STOP_ZOOM] chaque marqueur est visible (spec 13, E1 et E2). */
    const val CLUSTER_MAX_ZOOM = 13

    /** Zoom d'un arrêt choisi (recherche, dernier arrêt vu) : le quai réel est identifiable. */
    const val STOP_ZOOM = 17.0

    const val NEARBY_COUNT = 8

    /** Onglet « Dans la zone » : groupes listés au plus (D3, à valider) ; les passages ne sont chargés que pour les [NEARBY_COUNT] premiers (D7). */
    const val ZONE_COUNT = 30
}

/** Limites visibles de la carte (rapportées à chaque fin de mouvement) ; la zone ne traverse pas l'antiméridien (sans objet à Bordeaux). */
data class GeoBounds(val south: Double, val west: Double, val north: Double, val east: Double) {
    /** Bords inclus. */
    fun contains(point: GeoPoint): Boolean = point.latitude in south..north && point.longitude in west..east
}

/** Onglet du volet des arrêts (D11). */
enum class NearbyTab { Nearby, Zone }

/** Résultat de [zoneGroups] : [truncated] vrai s'il y avait plus de groupes que le plafond. */
data class ZoneGroups(val groups: List<NearbyGroup>, val truncated: Boolean)

/**
 * Onglet « Dans la zone » (D3) : arrêts dans [bounds] (bords inclus), regroupés par nom comme [nearbyGroups], triés par distance au
 * [center] de la carte (sans rayon), au plus [limit] groupes. Zone vide : aucun groupe.
 */
fun zoneGroups(stops: List<MapStop>, bounds: GeoBounds, center: GeoPoint, limit: Int = MapDefaults.ZONE_COUNT): ZoneGroups {
    val all = stops.asSequence()
        .filter { bounds.contains(it.position) }
        .groupBy { normalizeForSearch(it.name) }
        .values
        .flatMap { sameName -> clusterByProximity(sameName, NearbyDefaults.RADIUS_METERS).map { quays -> zoneGroupOf(quays, center) } }
        .sortedWith(compareBy({ it.distanceMeters }, { it.name }, { it.stopPointRef }))
        .toList()
    return ZoneGroups(all.take(limit), truncated = all.size > limit)
}

/**
 * Quais de même nom : un quai rejoint un groupe s'il est à [maxMeters] ou moins du quai le plus proche de ce groupe (chaînage) ; un
 * homonyme lointain forme son propre groupe (même règle spatiale que « Proches », sans rayon autour du centre).
 */
internal fun clusterByProximity(quays: List<MapStop>, maxMeters: Int): List<List<MapStop>> {
    val parent = IntArray(quays.size) { it }
    fun find(i: Int): Int { var r = i; while (parent[r] != r) r = parent[r]; return r }
    for (i in quays.indices) for (j in i + 1 until quays.size) {
        if (distanceMeters(quays[i].position, quays[j].position) <= maxMeters) parent[find(j)] = find(i)
    }
    return quays.indices.groupBy { find(it) }.values.map { idx -> idx.map { quays[it] } }
}

private fun zoneGroupOf(quays: List<MapStop>, center: GeoPoint): NearbyGroup {
    val withDistance = quays.map { it to distanceMeters(center, it.position) }
    val nearest = withDistance.minWith(compareBy({ it.second }, { it.first.stopPointRef }))
    return NearbyGroup(
        name = nearest.first.name,
        stopPointRef = nearest.first.stopPointRef,
        distanceMeters = nearest.second.toInt(),
        lines = quays.flatMap { it.lines }.distinctBy { it.lineRef }.sortedNaturally(),
        quays = quays.size,
        quayRefs = quays.map { it.stopPointRef }.sorted(),
    )
}

/** Arrêts du centre de la carte : regroupés par nom, à moins de [NearbyDefaults.RADIUS_METERS] (groupe : quai le plus proche), du plus proche au plus éloigné, au plus [limit]. */
fun nearbyCenterGroups(
    stops: List<MapStop>,
    center: GeoPoint,
    limit: Int = MapDefaults.NEARBY_COUNT,
    radiusMeters: Int = NearbyDefaults.RADIUS_METERS,
): List<NearbyGroup> =
    nearbyGroups(stops, center, radiusMeters = radiusMeters, limit = limit)

/**
 * Choix d'un arrêt d'étape sur la carte (C4, specs/09 §3.6) : la carte montre le tracé du couple [lineRef] + [directionRef] et
 * seulement ses arrêts. Pour la descente ([alight]), [afterStopRef] est la montée déjà choisie : seuls les arrêts situés après elle,
 * dans le sens, sont proposés (sans montée choisie, tous les arrêts du couple).
 */
data class PickConstraint(
    val lineRef: String,
    val directionRef: String,
    val lineCode: String,
    val alight: Boolean = false,
    val afterStopRef: String? = null,
) {
    val isAlight: Boolean get() = alight
}

/**
 * « Voir sur la carte » depuis la fiche d'un favori (C4, specs/09 §3.7) : la carte s'ouvre sur la fiche de l'arrêt [stopPointRef], avec le
 * couple [lineRef] + [directionRef] du favori sélectionné.
 */
data class MapFocus(val stopPointRef: String, val lineRef: String, val directionRef: String)

/** Un couple ligne + sens (specs/09 §2). */
data class CoupleKey(val lineRef: String, val directionRef: String)

data class Couple(
    val key: CoupleKey,
    val line: LineSummary,
    val label: String,
    /** Lecture vocale quand [label] est générique (« Aller »). */
    val spokenLabel: String? = null,
)

/** Demande de déplacement de la caméra ; l'[id] change à chaque demande (même cible redemandée = nouveau déplacement). */
data class CameraRequest(val id: Long, val target: GeoPoint, val zoom: Double, val padding: CameraPadding = CameraPadding.None)

/**
 * Zone de la carte masquée par des éléments d'interface (dp) : la cible de la caméra est centrée dans la zone restante (C6, specs/09 §20).
 * [bottomDp] = hauteur du volet (et de la barre de navigation) ; [topDp] = barre d'état et recherche.
 */
data class CameraPadding(val topDp: Float = 0f, val bottomDp: Float = 0f) {
    companion object {
        val None = CameraPadding()
    }
}

/** Tracé du couple sélectionné, déjà coloré pour les deux thèmes (ARGB). */
data class RouteOverlay(val key: CoupleKey, val points: List<GeoPoint>, val colorLight: Int, val colorDark: Int)

sealed interface SheetPassages {
    data object Loading : SheetPassages

    /** Impossible de joindre stop-monitoring (réseau ou serveur) : le tracé et les favoris restent utilisables. */
    data object Failed : SheetPassages

    data class Loaded(val batch: DepartureBatch, val fetchedAt: Instant) : SheetPassages
}

/** Fiche d'arrêt à trois crans (specs/09 §3.3) : [detent], « Tous les horaires » ([timetable]) et détail d'une course ([course]). */
data class StopSheet(
    val stop: MapStop,
    val wheelchair: Wheelchair = Wheelchair.Unknown,
    val couples: List<Couple> = emptyList(),
    val selected: CoupleKey? = null,
    /** Arrêt à plusieurs lignes : la page de la ligne du couple [selected] est ouverte par-dessus la liste des passages (C11). */
    val linePage: Boolean = false,
    val passages: SheetPassages = SheetPassages.Loading,
    /** Couple dont le retrait du favori attend une confirmation. */
    val confirmRemove: CoupleKey? = null,
    val routeUnavailable: Boolean = false,
    /** Actualisation des passages en cours (les anciens restent affichés). */
    val refreshing: Boolean = false,
    /** Horaires du jour choisi pour le couple sélectionné ; `null` tant que les couples ne sont pas connus. */
    val timetable: DayTimetable? = null,
    /** Course ouverte (détail) ; la page est conservée dessous. */
    val course: CourseView? = null,
    /** Faux tant que les couples ne sont pas construits : « aucun couple » n'est pas encore une réponse. */
    val couplesReady: Boolean = false,
    /** Quai sur lequel la fiche a été ouverte : identifie la fiche ; [stop] en change quand le couple choisi est d'un autre quai (C9). */
    val openedRef: String = stop.stopPointRef,
    /** Quai de chaque couple de la zone ; un couple absent est porté par le quai de [stop]. */
    val quays: Map<CoupleKey, String> = emptyMap(),
    /** Quais de la zone de l'arrêt : un favori du couple sur l'un d'eux est reconnu par la fiche. */
    val zoneRefs: Set<String> = emptySet(),
    /** Couples dont le GTFS confirme le quai : les passages observés ne les retirent pas. */
    val confirmed: Set<CoupleKey> = emptySet(),
    /** Passages des autres quais de la zone ; ceux du quai de [stop] sont dans [passages]. */
    val otherPassages: Map<String, SheetPassages> = emptyMap(),
) {
    val selectedCouple: Couple? get() = couples.firstOrNull { it.key == selected }

    /** Vrai si les couples connus portent plusieurs lignes. */
    val severalLines: Boolean get() = couples.distinctBy { it.line.lineRef }.size > 1

    /** La page montre une ligne (arrêt à une ligne, ou ligne choisie dans la liste) : tracé, anneaux, bus et horaires. */
    val showsLine: Boolean get() = couplesReady && (linePage || !severalLines)

    /** Quai qui porte le couple [key]. */
    fun quayOf(key: CoupleKey): String = quays[key] ?: stop.stopPointRef

    /** Passages lus au quai du couple [key]. */
    fun passagesFor(key: CoupleKey): SheetPassages = quayOf(key).let { if (it == stop.stopPointRef) passages else otherPassages[it] ?: SheetPassages.Loading }

    /** Passages d'un couple à l'instant [now] (règles de S3 : minutes, « Proche », heures au-delà, théorique signalé). */
    fun passagesOf(key: CoupleKey, now: Instant, presenter: DeparturePresenter, limit: Int): List<DepartureDisplay> =
        passagesFor(key).passagesOf(key, now, presenter, limit)

    fun ageAt(now: Instant): DataAge? =
        (passages as? SheetPassages.Loaded)?.let { DataAge.of(it.batch.responseAt, it.fetchedAt, now) }
}

/** Passages du couple [key] dans [this] (règles de S3 : minutes, « Proche », heures au-delà, théorique signalé) ; vide tant que rien n'est chargé. */
fun SheetPassages.passagesOf(key: CoupleKey, now: Instant, presenter: DeparturePresenter, limit: Int): List<DepartureDisplay> {
    val loaded = this as? SheetPassages.Loaded ?: return emptyList()
    val age = DataAge.of(loaded.batch.responseAt, loaded.fetchedAt, now)
    val matching = loaded.batch.departures.filter { it.lineRef == key.lineRef && it.directionRef == key.directionRef }
    return presenter.presentAll(matching, now, showClockTimes = age.showClockTimes, limit = limit)
}

/** Résultat de la barre de recherche de la carte (même moteur que E2). */
sealed interface MapSearch {
    data object Idle : MapSearch
    data object Loading : MapSearch
    data object Error : MapSearch
    data class NoResults(val query: String) : MapSearch
    data class Results(val groups: List<StopGroup>) : MapSearch
}

data class MapUiState(
    /** Faux tant que la liste des arrêts n'est pas lue (la carte attend pour se centrer une seule fois). */
    val ready: Boolean = false,
    val referentielEmpty: Boolean = false,
    val loadFailed: Boolean = false,
    val stops: List<MapStop> = emptyList(),
    val camera: CameraRequest = CameraRequest(0, MapDefaults.MERIGNAC, MapDefaults.DEFAULT_ZOOM),
    /** Dernier centre et zoom rapportés par la carte. */
    val center: GeoPoint = MapDefaults.MERIGNAC,
    val zoom: Double = MapDefaults.DEFAULT_ZOOM,
    val nearby: List<NearbyGroup> = emptyList(),
    val query: String = "",
    val search: MapSearch = MapSearch.Idle,
    val sheet: StopSheet? = null,
    val route: RouteOverlay? = null,
    val colors: Map<String, RouteColors> = emptyMap(),
    /** Tracés permanents des trams (spec 13, E5). */
    val tramTraces: List<RouteOverlay> = emptyList(),
    /** Arrêts du couple sélectionné de la fiche (E3). */
    val lineStops: LineStops? = null,
    val favorites: List<Favorite> = emptyList(),
    /** Messages du réseau (cache S4) et date de leur dernière récupération ; filtrés à l'affichage sur la ligne du couple. */
    val alerts: List<Alert> = emptyList(),
    val alertsFetchedAt: Instant? = null,
    val now: Instant = Instant.EPOCH,
    val pickMode: Boolean = false,
    /** Dernier message de la recherche : « plusieurs quais, touchez celui voulu ». */
    val severalQuays: Boolean = false,
    /** Position de l'utilisateur (C3), en mémoire seulement : jamais stockée ni envoyée ; `null` tant qu'il n'a pas touché « Ma position ». */
    val userFix: UserFix? = null,
    /** Arrêts proches de [userFix] (rayon et nombre : [NearbyDefaults]), regroupés par nom. */
    val userNearby: List<NearbyGroup> = emptyList(),
    val locate: LocateStatus = LocateStatus.Idle,
    /** Choix d'un arrêt d'étape (C4) ; `null` pour la carte libre et le choix d'un favori. */
    val pickConstraint: PickConstraint? = null,
    /** Tracé du couple de [pickConstraint], affiché tant qu'aucune fiche ne montre le sien. */
    val pickRoute: RouteOverlay? = null,
    /** L'ordre des arrêts est inconnu (pas d'horaires GTFS) : tous les arrêts de la ligne sont proposés, sans filtre « après la montée ». */
    val pickOrderUnknown: Boolean = false,
    /** La montée est le terminus du sens : l'ordre est connu, aucun arrêt ne suit. */
    val pickNoStopAfter: Boolean = false,
    /** Cran du volet « arrêts proches » (C6) : réduit à l'ouverture, ne disparaît jamais. Sans rapport avec le cran de la fiche d'un arrêt. */
    val nearbyDetent: SheetDetent = SheetDetent.Collapsed,
    /** Onglet choisi du volet (C8, D11). */
    val nearbyTab: NearbyTab = NearbyTab.Nearby,
    /** Limites visibles de la carte (C8) ; `null` tant que la carte ne les a pas rapportées. */
    val visibleBounds: GeoBounds? = null,
    /** Groupes de l'onglet « Dans la zone » (vides sous le zoom [MapDefaults.MIN_STOP_ZOOM] ou sans limites) ; [zoneTruncated] : plafond atteint. */
    val zone: List<NearbyGroup> = emptyList(),
    val zoneTruncated: Boolean = false,
    /**
     * Lignes de direction des groupes de [nearby] (clé : `stopPointRef` du groupe), lues dans le cache des passages (C7 T4).
     * Un groupe absent n'a pas encore ses couples ; un groupe jamais lu a des lignes `unavailable` (distinct de « Aucun passage prévu »).
     */
    val nearbyRows: Map<String, List<StopRow>> = emptyMap(),
    /**
     * Groupes de [nearby] dont le premier chargement des passages n'est pas terminé : leurs lignes `unavailable` sont « en attente »
     * (texte neutre « Chargement… »), pas « indisponibles » ; seul un échec réel, une fois le chargement terminé, l'est.
     */
    val nearbyPending: Set<String> = emptySet(),
    /** Bus du couple sélectionné de la fiche (C5) ; `null` : rien à afficher (ou pas encore lu). */
    val buses: BusLayer? = null,
    /** Zone masquée de la carte (volet en bas, recherche en haut), rapportée par l'écran ; sert de marge de caméra. */
    val cover: CameraPadding = CameraPadding.None,
    /** « Ma position » actif : la caméra recentre la position dans la zone visible quand le volet change de cran, jusqu'à un geste sur la carte. */
    val following: Boolean = false,
) {
    /** Faux tant que les arrêts ne sont pas lus (chargement, échec, référentiel vide) : « aucun arrêt proche » n'est alors pas une réponse. */
    val stopsAvailable: Boolean get() = ready && !loadFailed && stops.isNotEmpty()

    /** Zoom sous le seuil : réservé au message « Zoomez pour voir les arrêts de la zone » de l'onglet « Dans la zone » (D4, D11, non réalisé) ; plus de pastille sur la carte. */
    val showZoomHint: Boolean get() = zoom < MapDefaults.MIN_STOP_ZOOM

    /** Jour courant (Europe/Paris) selon l'horloge de l'application. */
    val today: java.time.LocalDate get() = now.atZone(ParisZone).toLocalDate()

    /** Info trafic de la ligne [lineRef] : messages actifs (règles de S4), perturbations d'abord. */
    fun trafficOf(lineRef: String): List<Alert> =
        alerts.filter { it.lineRef == lineRef }.displayable(now, alertsFetchedAt).sortedWith(TrafficOrder)
    val selectedStopRef: String? get() = sheet?.stop?.stopPointRef

    /** Favori correspondant au couple [key] à l'arrêt de la fiche, `null` s'il n'existe pas. */
    fun favoriteOf(key: CoupleKey): Favorite? = favoritesOf(key).firstOrNull()

    /** Favoris du couple sur un quai de la zone de la fiche, celui du quai du couple d'abord. */
    fun favoritesOf(key: CoupleKey): List<Favorite> {
        val current = sheet ?: return emptyList()
        val quay = current.quayOf(key)
        return favorites
            .filter { it.lineRef == key.lineRef && it.directionRef == key.directionRef && (it.stopPointRef == quay || it.stopPointRef in current.zoneRefs) }
            .sortedByDescending { it.stopPointRef == quay }
    }
}

/** Avancement de « Ma position » (specs/09 §7). */
sealed interface LocateStatus {
    data object Idle : LocateStatus
    data object Locating : LocateStatus
    data class Failed(val reason: LocateFailure) : LocateStatus
}

enum class LocateFailure {
    /** Permission refusée : on peut la redemander. */
    Denied,

    /** Permission refusée sans pouvoir être redemandée : seuls les réglages de l'application la rétablissent. */
    DeniedPermanently,

    /** Localisation désactivée dans les réglages de l'appareil. */
    Disabled,

    /** Aucune position obtenue (délai écoulé, aucun fournisseur). */
    Unavailable,
}

/** Dernier arrêt dont la fiche a été ouverte : centre de la carte à la prochaine ouverture, sauf si « Ma position » recentre ensuite la carte (C3). */
interface LastStopStore {
    suspend fun get(): String?

    suspend fun set(stopPointRef: String)
}

private val TrafficOrder = alertComparator { it }
