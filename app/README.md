# app/

Code de l'application Android (projet Gradle). Voir [`../specs/05-architecture.md`](../specs/05-architecture.md).

## Compiler

Prérequis : JDK 17 et le SDK Android (plateforme 35, build-tools 35.0.0).

- Android Studio : ouvrir le dossier `app/`.
- En ligne de commande :

```
cd app
./gradlew assembleDebug testDebugUnitTest lintDebug
```

Si le SDK n'est pas détecté, définir `ANDROID_HOME` ou créer `app/local.properties` (ignoré par git) avec `sdk.dir=/chemin/vers/sdk`.

## Architecture des paquets (`app/src/main/java/dev/karmakat/tbmieux`)

| Paquet | Contenu |
|---|---|
| `TbmieuxApplication`, `AppContainer` | Classe `Application` et conteneur d'injection manuel (OkHttp, Retrofit, Room, DataStore, dépôts) |
| `data/api` | `TbmApi` (Retrofit, 4 méthodes SIRI Lite), `TbmApiFactory` (intercepteurs `AccountKey`/`Accept`/`User-Agent`, nouvelle tentative unique, délais de 10 s), `TbmApiException`, `dto/` (kotlinx.serialization, tolérants) |
| `data/mapper` | DTO vers `domain`, `domain` vers entités Room |
| `data/db` | Room version 1 : `Line`, `LineDirection`, `StopArea`, `StopPoint`, `StopPointLine` ; `ReferentielDao` ; schémas exportés dans `app/schemas/` |
| `data/repository` | `ReferentielRepository` (refresh atomique + date dans DataStore), `DepartureRepository`, `AlertRepository` (sans cache avant S3/S4) |
| `domain` | Modèles purs Kotlin (`Line`, `StopPoint`, `Departure`, `Alert`...) et `normalizeForSearch` |
| `work` | `ReferentielWorker` et `ReferentielScheduler` (mise à jour tous les 7 jours + exécution unique si la base est vide) |
| `ui` | Écrans Compose et ViewModels (accueil : compteurs de lignes/arrêts et date de mise à jour) |

Les migrations Room s'ajoutent dans `TbmDatabase.MIGRATIONS` ; ne jamais utiliser de migration destructive (les favoris doivent survivre aux mises à jour). Les règles R8 propres au projet sont dans `app/proguard-rules.pro`.

## Tests

```
cd app
./gradlew testDebugUnitTest
```

Tests JVM uniquement (aucun émulateur) : parsing des réponses de `../specs/exemples/` (lues via la propriété système `tbmieux.examples.dir`, définie par Gradle), DAO Room avec Robolectric (mode SQLite `LEGACY`, SDK 34 fixé dans `src/test/resources/robolectric.properties`), dépôts avec MockWebServer. Au premier lancement, Robolectric télécharge les jars `android-all` (~150 Mo chacun) depuis Maven Central.

Le test « données réelles complètes » lit des copies hors dépôt (`/tmp/lines.json`, `/tmp/stops.json`, `/tmp/msg.json`, `/tmp/mon.json`) et est ignoré si elles sont absentes ; aucun test n'appelle l'API TBM réelle. Rapports : `app/app/build/reports/tests/testDebugUnitTest/index.html`.

## APK

L'APK debug est produit dans `app/app/build/outputs/apk/debug/app-debug.apk`. La CI GitHub Actions le publie en artefact (`tbmieux-debug-apk`) à chaque push et pull request.
