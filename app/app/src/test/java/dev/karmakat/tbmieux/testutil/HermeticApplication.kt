package dev.karmakat.tbmieux.testutil

import dev.karmakat.tbmieux.AppContainer
import dev.karmakat.tbmieux.TbmieuxApplication
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.OkHttpClient

/**
 * Application des tests Robolectric (déclarée dans `robolectric.properties`) : le vrai [AppContainer] (Room, DataStore, dépôts)
 * mais un client HTTP qui échoue localement, avant toute résolution DNS ou connexion. Les tests n'appellent jamais l'API TBM.
 */
class HermeticApplication : TbmieuxApplication() {
    override fun createContainer(): AppContainer = AppContainer(this, okHttpClientFactory = { offlineOkHttpClient() }, gtfsHttpClientFactory = { offlineOkHttpClient() })

    companion object {
        /** Nombre de requêtes bloquées (diagnostic : un test qui en provoque une l'a fait par un chemin réseau réel). */
        val blockedRequests = AtomicInteger()

        fun offlineOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                blockedRequests.incrementAndGet()
                throw IOException("Hors ligne (test hermétique) : ${chain.request().url.host}")
            }
            .build()
    }
}
