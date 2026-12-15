package dev.karmakat.tbmieux.domain

import kotlinx.coroutines.flow.Flow

/** Libellé d'une ligne du référentiel (peut être absente : voir [LineLabel]). */
data class LineInfo(val code: String, val name: String)

/** Lignes connues du référentiel, par identifiant de ligne ; réémises quand le référentiel est remplacé. */
interface LineDirectory {
    fun observe(): Flow<Map<String, LineInfo>>
}

/** Code affiché d'une ligne : celui du référentiel, sinon déduit de l'identifiant, sinon l'identifiant lui-même. */
fun Map<String, LineInfo>.codeOf(lineRef: String): String = this[lineRef]?.code ?: fallbackLineCode(lineRef) ?: lineRef
