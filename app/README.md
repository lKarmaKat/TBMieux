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
| `data/db` | Room version 3 : référentiels (`Line`, `LineDirection`, `StopArea`, `StopPoint`, `StopPointLine`, `ReferentielDao`), `Favorite` (`FavoriteDao`) et cache des passages (`departure_cache` : clé primaire arrêt + ligne + direction + course, `stop_fetch` : date d'actualisation par arrêt, `DepartureCacheDao`) ; aucune clé étrangère entre ces tables ; migrations `MIGRATION_1_2` et `MIGRATION_2_3` ; schémas exportés dans `app/schemas/` |
| `data/repository` | `ReferentielRepository` (refresh atomique + date dans DataStore), `DepartureRepository` (appel réseau seul ; `asRefreshSource()` classe les erreurs réseau / serveur), `RoomDepartureCache`, `AlertRepository` (sans cache avant S4), `RoomFavoriteRepository`, `StopCatalogRepository` (recherche d'arrêts groupée par nom) |
| `domain` | Modèles purs Kotlin (`Line`, `StopPoint`, `Departure`, `Alert`, `Favorite`...), interfaces `FavoriteRepository` et `StopCatalog`, `normalizeForSearch`, tri naturel des lignes (`LineCodeComparator`), regroupement des zones homonymes (`groupStopAreas`), `DirectionResolver` (libellé de direction : `DirectionName`, puis destinations de lines-discovery, puis « Sens N »), `DeparturePresenter` (règles d'affichage des temps, ancienneté `DataAge`, « sens à vérifier » : sans Android, horloge fournie par l'appelant, réutilisable par les widgets de S6), `RefreshDepartures` (cas d'usage d'actualisation) et interface `DepartureCache` |
| `work` | `ReferentielWorker` et `ReferentielScheduler` (mise à jour tous les 7 jours + exécution unique si la base est vide) |
| `ui` | Écrans Compose et ViewModels : `navigation/` (NavHost), `favorites/` (E1), `add/` (E2), `detail/` (E3), `common/` (pastille de ligne, `DepartureTextFormatter` : textes et description vocale des passages), `theme/` |

Les migrations Room s'ajoutent dans `TbmDatabase.MIGRATIONS` ; ne jamais utiliser de migration destructive (les favoris doivent survivre aux mises à jour). Les règles R8 propres au projet sont dans `app/proguard-rules.pro`.

## Écrans et navigation (S2)

`MainActivity` héberge un `NavHost` (`ui/navigation/TbmNavHost.kt`, navigation-compose) avec trois destinations :

- **E1 « Mes favoris »** (`favorites`, écran d'accueil) : liste (pastille de ligne, arrêt, direction), glisser-déposer par la poignée (bibliothèque `sh.calvin.reorderable`), balayage pour supprimer avec Snackbar « Annuler », actions d'accessibilité TalkBack (monter, descendre, supprimer), état vide avec bouton d'ajout, pied de page « Référentiel : N lignes, M arrêts — màj date ». Depuis S3, chaque favori affiche ses passages (voir ci-dessous).
- **E2 « Ajouter un favori »** (`add-favorite`, voie « recherche d'arrêt » uniquement) : recherche (debounce, insensible casse/accents/tirets, sous-chaîne) → résultats groupés par nom avec les lignes desservies → choix de l'arrêt physique (sauté s'il n'y en a qu'un ; les arrêts sans ligne ne sont pas proposés) → ligne (tri naturel) → direction (appel `stop-monitoring` avec indicateur de chargement ; repli silencieux sur les directions connues de la ligne, signalé « non confirmée ») → ajout. Un doublon affiche « Déjà dans vos favoris » et reste sur l'écran. Référentiel vide : message « Données en cours de téléchargement… » et bouton qui relance `ReferentielScheduler`.

- **E3 « Détail d'un favori »** (`favorite/{favoriteId}`, appui sur un favori de E1) : jusqu'à 8 passages (heure prévue, minutes restantes, écart avec le théorique, horaire théorique signalé comme tel), message « Sens à vérifier », tirer pour rafraîchir (l'arrêt du favori seulement), bouton « Supprimer ce favori » avec boîte de confirmation (l'écran se referme quand le favori n'existe plus). Pas de perturbations (S4) ni de widget (S6).

Les textes d'interface sont dans `res/values/strings.xml`.

## Prochains passages (S3)

Flux : `RefreshDepartures` → `stop-monitoring` (une requête par arrêt distinct, `LineRef` seulement si l'arrêt n'a qu'une ligne favorite) → écriture atomique par arrêt dans `departure_cache`/`stop_fetch` → les écrans observent le cache (Flow Room) et calculent l'affichage avec `DeparturePresenter` et l'horloge injectable (`AppContainer.clock`, `java.time.Clock`).

- Cache : on garde les passages des lignes favorites de l'arrêt, **toutes directions confondues** (l'autre direction sert à détecter le « sens à vérifier ») ; le filtre par direction se fait à l'affichage. Purge des passages échus depuis plus de 2 min et des arrêts qui ne sont plus favoris à chaque actualisation.
- Échecs isolés par arrêt (le cache de l'arrêt en échec est conservé), au plus 3 arrêts en parallèle, annulation propagée. Une réponse 200 « cassée » (sans livraison, sans horodatage, `Status: false`, visites toutes inexploitables) est une erreur serveur et jamais « aucun passage » ; un arrêt de nuit valide (`Status: true`, aucune visite) reste un cas normal.
- Plafond de charge : un arrêt actualisé depuis moins de 15 s n'est pas redemandé (sauf tirer pour rafraîchir), et deux écrans qui actualisent en même temps ne redemandent pas le même arrêt (`RefreshResult.skipped`). `RefreshDepartures.coverage` mémorise les lignes récupérées par arrêt : un favori ajouté sur un arrêt déjà en cache n'affiche pas « Aucun passage prévu » avant sa première récupération.
- « Sens à vérifier » : confirmé après 2 actualisations successives avec la même anomalie (`SuspectDirectionTracker`, en mémoire, partagé entre E1 et E3).
- Temps (specs/02, 03) : minutes = plancher de (prévu − maintenant) ; < 1 min « À l'approche » ; ≥ 60 min ou donnée de plus de 5 min : heure « HH:mm » (Europe/Paris) ; écart seulement si |écart| ≥ 1 min (« +2 min », « −1 min », tronqué vers zéro) ; sans heure temps réel : `~HH:mm`, jamais en minutes ; passages échus (≤ 0) masqués ; âge de la donnée : fraîche < 5 min, heures de 5 à 15 min inclus, grisée au-delà de 15 min ; âge = max(maintenant − `ResponseTimestamp`, maintenant − instant de réception), et au moins « heures » si ces deux horloges s'écartent de plus de 60 s (téléphone mal réglé). « Aucun passage prévu » seulement sur une donnée fraîche ; sinon « Données trop anciennes ».
- E1 : actualisation à l'ouverture de l'écran / retour de l'appli (`ON_START`), au plus une fois toutes les 30 s ; tirer pour rafraîchir sans limite (ignoré si une actualisation est en cours) ; recalcul des minutes toutes les 15 s sans requête tant que l'écran est visible (la collecte du ViewModel s'arrête 5 s après la sortie de l'écran) ; en cas d'échec, bandeau non bloquant, dernières données conservées avec leur âge.
- Accessibilité : chaque favori est une seule cible TalkBack décrite en entier (« Ligne 1, Manège, direction Artigues Blancherie, prochain passage dans 4 minutes, puis 12 minutes »), avec les actions personnalisées monter / descendre / supprimer.

## Tests

```
cd app
./gradlew testDebugUnitTest
```

Tests JVM uniquement (aucun émulateur) : parsing des réponses de `../specs/exemples/` (lues via la propriété système `tbmieux.examples.dir`, définie par Gradle), DAO Room avec Robolectric (mode SQLite `LEGACY`, SDK 34 fixé dans `src/test/resources/robolectric.properties`), dépôts avec MockWebServer, migrations Room 1 vers 2 et 2 vers 3 (base ancienne fabriquée depuis `schemas/.../N.json`, propriété `tbmieux.schemas.dir`, puis ouverte avec les migrations de production), DAO et cache des passages, règles de temps (`DeparturePresenter`), `RefreshDepartures` (faux dépôts, parallélisme, annulation), textes et description vocale, résolveur de direction, tri naturel, regroupement des zones, ViewModels (Turbine, faux dépôts et `TestClock` dans `src/test/.../testutil` : l'horloge de test doit être avancée avec le temps virtuel des coroutines ; ne pas utiliser `advanceUntilIdle()` pendant que le ticker est collecté). Chaque nouvelle version de schéma Room doit ajouter sa migration dans `TbmDatabase.MIGRATIONS` et son test. Au premier lancement, Robolectric télécharge les jars `android-all` (~150 Mo chacun) depuis Maven Central.

Le test « données réelles complètes » lit des copies hors dépôt (`/tmp/lines.json`, `/tmp/stops.json`, `/tmp/msg.json`, `/tmp/mon.json`) et est ignoré si elles sont absentes ; aucun test n'appelle l'API TBM réelle. Rapports : `app/app/build/reports/tests/testDebugUnitTest/index.html`.

## APK

L'APK debug est produit dans `app/app/build/outputs/apk/debug/app-debug.apk`. La CI GitHub Actions le publie en artefact (`tbmieux-debug-apk`) à chaque push et pull request.
