package dev.karmakat.tbmieux

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.karmakat.tbmieux.data.api.TbmApi
import dev.karmakat.tbmieux.data.api.TbmApiFactory
import dev.karmakat.tbmieux.data.db.TbmDatabase
import dev.karmakat.tbmieux.data.repository.AlertRepository
import dev.karmakat.tbmieux.data.repository.DepartureRepository
import dev.karmakat.tbmieux.data.repository.ReferentielRepository
import dev.karmakat.tbmieux.work.ReferentielRefresher
import dev.karmakat.tbmieux.work.ReferentielWorkerDependencies
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

/** Conteneur d'injection manuel (un seul module : pas de Hilt/Koin). Tout est créé à la demande. */
class AppContainer(context: Context) : ReferentielWorkerDependencies {
    private val appContext = context.applicationContext

    val okHttpClient: OkHttpClient by lazy {
        TbmApiFactory.createOkHttpClient(userAgent = "TBMieux/${BuildConfig.VERSION_NAME}")
    }

    val tbmApi: TbmApi by lazy { TbmApiFactory.createApi(okHttpClient) }

    val database: TbmDatabase by lazy { TbmDatabase.create(appContext) }

    val dataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { appContext.preferencesDataStoreFile("settings") },
        )
    }

    val referentielRepository: ReferentielRepository by lazy {
        ReferentielRepository(tbmApi, database.referentielDao(), dataStore)
    }

    override val referentielRefresher: ReferentielRefresher = ReferentielRefresher { referentielRepository.refresh() }

    val departureRepository: DepartureRepository by lazy { DepartureRepository(tbmApi) }

    val alertRepository: AlertRepository by lazy { AlertRepository(tbmApi) }
}
