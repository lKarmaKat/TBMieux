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
