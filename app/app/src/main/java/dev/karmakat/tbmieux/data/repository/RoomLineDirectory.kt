package dev.karmakat.tbmieux.data.repository

import dev.karmakat.tbmieux.data.db.ReferentielDao
import dev.karmakat.tbmieux.domain.LineDirectory
import dev.karmakat.tbmieux.domain.LineInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomLineDirectory(private val dao: ReferentielDao) : LineDirectory {
    override fun observe(): Flow<Map<String, LineInfo>> =
        dao.observeLines().map { lines -> lines.associate { it.lineRef to LineInfo(it.code, it.name) } }
}
