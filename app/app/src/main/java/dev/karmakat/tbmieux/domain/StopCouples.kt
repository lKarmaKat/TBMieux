package dev.karmakat.tbmieux.domain

/**
 * Couples (ligne, sens) d'un arrêt, dans l'ordre des lignes puis des sens. Fonction pure : les sources sont des lambdas
 * ([optionsForLine] : sens d'une ligne ; [headsign] : terminus d'un sens, null si inconnu). Elles gèrent leurs propres erreurs ;
 * rien n'est avalé ici, donc l'annulation d'une coroutine se propage.
 *
 * Libellé générique (« Aller ») : le terminus, s'il existe, le remplace et la lecture vocale devient inutile.
 * Contrainte de tracé : seule sa ligne est gardée, puis son sens ; si aucun couple n'a ce sens, la liste de la ligne est conservée.
 */
suspend fun buildStopCouples(
    lines: List<LineSummary>,
    constraint: PickConstraint?,
    optionsForLine: suspend (lineRef: String) -> List<DirectionOption>,
    headsign: suspend (lineRef: String, directionRef: String) -> String?,
): List<Couple> {
    val result = ArrayList<Couple>()
    for (line in lines) {
        if (constraint != null && line.lineRef != constraint.lineRef) continue
        for (option in optionsForLine(line.lineRef)) {
            val terminus = if (option.spokenLabel != null) headsign(line.lineRef, option.directionRef) else null
            result += Couple(
                key = CoupleKey(line.lineRef, option.directionRef),
                line = line,
                label = terminus ?: option.label,
                spokenLabel = if (terminus == null) option.spokenLabel else null,
            )
        }
    }
    val wanted = constraint?.let { c -> result.filter { it.key.directionRef == c.directionRef } }
    return if (wanted.isNullOrEmpty()) result else wanted
}

/**
 * Quai de chaque couple d'une zone (C9) : [couples] = couples gardés, [quays] = quai qui porte chacun, [departing] = couples qui
 * partent du quai touché. [quays] vide : rien n'est résolu, tous les couples restent sur le quai touché.
 * [confirmed] = couples dont le GTFS confirme le quai.
 */
data class ZoneCouples(
    val couples: List<Couple>,
    val quays: Map<CoupleKey, String>,
    val departing: Set<CoupleKey>,
    val confirmed: Set<CoupleKey> = emptySet(),
)

/**
 * Attribue à chaque couple le quai de la zone qui le dessert, d'après les [sequences] d'arrêts du GTFS. Priorité : le quai
 * [touched] s'il en part, sinon un autre quai ([others], du plus proche au plus lointain) d'où il part, sinon un quai où il ne
 * fait que se terminer (le quai touché d'abord). Un couple sans séquence reste sur le quai touché ; un couple qu'aucun quai de la
 * zone ne dessert est écarté. [pinned] (favori ouvert ou passage observé) reste sur le quai touché s'il y est desservi ; sinon un
 * quai d'un favori du couple ([favoriteQuays]) qui le dessert le garde. Si le quai touché n'est dans aucune séquence, ou si plus
 * aucun couple ne reste, rien n'est résolu.
 */
fun assignQuays(
    couples: List<Couple>,
    touched: String,
    others: List<String>,
    sequences: Map<CoupleKey, List<List<String>>>,
    pinned: CoupleKey? = null,
    favoriteQuays: Map<CoupleKey, Set<String>> = emptyMap(),
): ZoneCouples {
    val unresolved = ZoneCouples(couples, emptyMap(), couples.map { it.key }.toSet())
    if (couples.none { couple -> sequences[couple.key].orEmpty().any { touched in it } }) return unresolved
    val quays = LinkedHashMap<CoupleKey, String>()
    val departing = HashSet<CoupleKey>()
    val zone = listOf(touched) + others
    for (couple in couples) {
        val key = couple.key
        val known = sequences[key].orEmpty()
        fun departs(quay: String) = known.any { it.indexOf(quay).let { i -> i >= 0 && i < it.lastIndex } }
        fun serves(quay: String) = known.any { quay in it }
        val favored = zone.filter { it in favoriteQuays[key].orEmpty() }
        val quay = when {
            known.isEmpty() -> touched
            key == pinned && serves(touched) -> touched
            else -> favored.firstOrNull(::departs) ?: favored.firstOrNull(::serves) ?: zone.firstOrNull(::departs) ?: zone.firstOrNull(::serves)
        } ?: continue
        quays[key] = quay
        if (quay == touched && (known.isEmpty() || departs(touched))) departing += key
    }
    if (quays.isEmpty()) return unresolved
    val confirmed = quays.keys.filter { sequences[it].orEmpty().isNotEmpty() }.toSet()
    return ZoneCouples(couples.filter { it.key in quays }, quays, departing, confirmed)
}
