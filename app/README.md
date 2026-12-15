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
| `data/db` | Room version 2 : référentiels (`Line`, `LineDirection`, `StopArea`, `StopPoint`, `StopPointLine`, `ReferentielDao`) et `Favorite` (`FavoriteDao`, sans clé étrangère vers les référentiels) ; migration `MIGRATION_1_2` ; schémas exportés dans `app/schemas/` |
| `data/repository` | `ReferentielRepository` (refresh atomique + date dans DataStore), `DepartureRepository`, `AlertRepository` (sans cache avant S3/S4), `RoomFavoriteRepository`, `StopCatalogRepository` (recherche d'arrêts groupée par nom) |
| `domain` | Modèles purs Kotlin (`Line`, `StopPoint`, `Departure`, `Alert`, `Favorite`...), interfaces `FavoriteRepository` et `StopCatalog`, `normalizeForSearch`, tri naturel des lignes (`LineCodeComparator`), regroupement des zones homonymes (`groupStopAreas`), `DirectionResolver` (libellé de direction : `DirectionName`, puis destinations de lines-discovery, puis « Sens N ») |
| `work` | `ReferentielWorker` et `ReferentielScheduler` (mise à jour tous les 7 jours + exécution unique si la base est vide) |
| `ui` | Écrans Compose et ViewModels : `navigation/` (NavHost), `favorites/` (E1), `add/` (E2), `common/` (pastille de ligne), `theme/` |

Les migrations Room s'ajoutent dans `TbmDatabase.MIGRATIONS` ; ne jamais utiliser de migration destructive (les favoris doivent survivre aux mises à jour). Les règles R8 propres au projet sont dans `app/proguard-rules.pro`.

## Écrans et navigation (S2)

`MainActivity` héberge un `NavHost` (`ui/navigation/TbmNavHost.kt`, navigation-compose) avec deux destinations :

- **E1 « Mes favoris »** (`favorites`, écran d'accueil) : liste (pastille de ligne, arrêt, direction), glisser-déposer par la poignée (bibliothèque `sh.calvin.reorderable`), balayage pour supprimer avec Snackbar « Annuler », actions d'accessibilité TalkBack (monter, descendre, supprimer), état vide avec bouton d'ajout, pied de page « Référentiel : N lignes, M arrêts — màj date ». Pas encore de passages (S3).
- **E2 « Ajouter un favori »** (`add-favorite`, voie « recherche d'arrêt » uniquement) : recherche (debounce, insensible casse/accents/tirets, sous-chaîne) → résultats groupés par nom avec les lignes desservies → choix de l'arrêt physique (sauté s'il n'y en a qu'un ; les arrêts sans ligne ne sont pas proposés) → ligne (tri naturel) → direction (appel `stop-monitoring` avec indicateur de chargement ; repli silencieux sur les directions connues de la ligne, signalé « non confirmée ») → ajout. Un doublon affiche « Déjà dans vos favoris » et reste sur l'écran. Référentiel vide : message « Données en cours de téléchargement… » et bouton qui relance `ReferentielScheduler`.

Les textes d'interface sont dans `res/values/strings.xml`.

## Tests

```
cd app
./gradlew testDebugUnitTest
```

Tests JVM uniquement (aucun émulateur) : parsing des réponses de `../specs/exemples/` (lues via la propriété système `tbmieux.examples.dir`, définie par Gradle), DAO Room avec Robolectric (mode SQLite `LEGACY`, SDK 34 fixé dans `src/test/resources/robolectric.properties`), dépôts avec MockWebServer, migration Room 1 vers 2 (base v1 fabriquée depuis `schemas/.../1.json`, propriété `tbmieux.schemas.dir`, puis ouverte avec les migrations de production), résolveur de direction, tri naturel, regroupement des zones, ViewModels (Turbine, faux dépôts dans `src/test/.../testutil`). Chaque nouvelle version de schéma Room doit ajouter sa migration dans `TbmDatabase.MIGRATIONS` et son test. Au premier lancement, Robolectric télécharge les jars `android-all` (~150 Mo chacun) depuis Maven Central.

Le test « données réelles complètes » lit des copies hors dépôt (`/tmp/lines.json`, `/tmp/stops.json`, `/tmp/msg.json`, `/tmp/mon.json`) et est ignoré si elles sont absentes ; aucun test n'appelle l'API TBM réelle. Rapports : `app/app/build/reports/tests/testDebugUnitTest/index.html`.

## APK

L'APK debug est produit dans `app/app/build/outputs/apk/debug/app-debug.apk`. La CI GitHub Actions le publie en artefact (`tbmieux-debug-apk`) à chaque push et pull request.
