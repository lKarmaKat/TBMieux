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
| `data/db` | Room version 4 : référentiels (`Line`, `LineDirection`, `StopArea`, `StopPoint`, `StopPointLine`, `ReferentielDao`), `Favorite` (`FavoriteDao`), cache des passages (`departure_cache` : clé primaire arrêt + ligne + direction + course, `stop_fetch` : date d'actualisation par arrêt, `DepartureCacheDao`) et cache des perturbations (`alert_cache` : clé primaire message + ligne, `alert_fetch` : date de la dernière récupération réussie, `AlertCacheDao`) ; aucune clé étrangère entre ces tables ; migrations `MIGRATION_1_2`, `MIGRATION_2_3` et `MIGRATION_3_4` ; schémas exportés dans `app/schemas/` |
| `data/repository` | `ReferentielRepository` (refresh atomique + date dans DataStore), `DepartureRepository` (appel réseau seul ; `asRefreshSource()` classe les erreurs réseau / serveur), `RoomDepartureCache`, `AlertRepository` (appel réseau seul ; `asRefreshSource()` classe les erreurs), `RoomAlertCache`, `RoomLineDirectory`, `RoomFavoriteRepository`, `StopCatalogRepository` (recherche d'arrêts groupée par nom) |
| `domain` | Modèles purs Kotlin (`Line`, `StopPoint`, `Departure`, `Alert`, `Favorite`...), interfaces `FavoriteRepository` et `StopCatalog`, `normalizeForSearch`, tri naturel des lignes (`LineCodeComparator`), regroupement des zones homonymes (`groupStopAreas`), `DirectionResolver` (libellé de direction : `DirectionName`, puis destinations de lines-discovery, puis « Sens N »), `DeparturePresenter` (règles d'affichage des temps, ancienneté `DataAge`, « sens à vérifier » : sans Android, horloge fournie par l'appelant, réutilisable par les widgets de S6), `RefreshDepartures` (cas d'usage d'actualisation) et interface `DepartureCache` ; perturbations : `Alert`, `AlertRules` (règle « actif », tri, gravité par ligne), `AlertText` (nettoyage des textes), `RefreshAlerts` et interfaces `AlertCache`, `AlertSource`, `LineDirectory` |
| `work` | `ReferentielWorker` et `ReferentielScheduler` (mise à jour tous les 7 jours + exécution unique si la base est vide) |
| `ui` | Écrans Compose et ViewModels : `navigation/` (NavHost), `favorites/` (E1), `add/` (E2), `detail/` (E3), `alerts/` (E4), `common/` (pastille de ligne, `DepartureTextFormatter` : textes et description vocale des passages, `AlertTextFormatter` et `AlertCard` : messages), `theme/` |

Les migrations Room s'ajoutent dans `TbmDatabase.MIGRATIONS` ; ne jamais utiliser de migration destructive (les favoris doivent survivre aux mises à jour). Les règles R8 propres au projet sont dans `app/proguard-rules.pro`.

## Écrans et navigation (S2)

`MainActivity` héberge un `NavHost` (`ui/navigation/TbmNavHost.kt`, navigation-compose) avec quatre destinations :

- **E1 « Mes favoris »** (`favorites`, écran d'accueil) : liste (pastille de ligne, arrêt, direction), glisser-déposer par la poignée (bibliothèque `sh.calvin.reorderable`), balayage pour supprimer avec Snackbar « Annuler », actions d'accessibilité TalkBack (monter, descendre, supprimer), état vide avec bouton d'ajout, pied de page « Référentiel : N lignes, M arrêts — màj date ». Depuis S3, chaque favori affiche ses passages (voir ci-dessous).
- **E2 « Ajouter un favori »** (`add-favorite`, voie « recherche d'arrêt » uniquement) : recherche (debounce, insensible casse/accents/tirets, sous-chaîne) → résultats groupés par nom avec les lignes desservies → choix de l'arrêt physique (sauté s'il n'y en a qu'un ; les arrêts sans ligne ne sont pas proposés) → ligne (tri naturel) → direction (appel `stop-monitoring` avec indicateur de chargement ; repli silencieux sur les directions connues de la ligne, signalé « non confirmée ») → ajout. Un doublon affiche « Déjà dans vos favoris » et reste sur l'écran. Référentiel vide : message « Données en cours de téléchargement… » et bouton qui relance `ReferentielScheduler`.

- **E3 « Détail d'un favori »** (`favorite/{favoriteId}`, appui sur un favori de E1) : jusqu'à 8 passages (heure prévue, minutes restantes, écart avec le théorique, horaire théorique signalé comme tel), message « Sens à vérifier », tirer pour rafraîchir (l'arrêt du favori seulement), bouton « Supprimer ce favori » avec boîte de confirmation (l'écran se referme quand le favori n'existe plus). Depuis S4, section « Perturbations et informations » de la ligne ; pas de widget (S6).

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

## Perturbations (S4)

Flux : `RefreshAlerts` → `general-message` (une requête pour tout le réseau) → remplacement atomique de `alert_cache` + `alert_fetch` → les écrans observent le cache (`AlertCache.observe()`, requête Room unique : jamais de jeu vide ni mélangé) et filtrent sur l'horloge injectée (`AppContainer.clock`).

- Cache : **tous** les messages du réseau, une ligne par couple (message, ligne) ; le filtrage par lignes de favoris se fait à l'affichage. Un message sans `LineRef` est ignoré ; un identifiant en double garde la version la plus élevée. Purge à chaque écriture des messages dont `validUntil <= maintenant` ; ceux sans `validUntil` restent tant que le serveur les renvoie.
- Règle « actif » : `validUntil == null || validUntil > maintenant` (un message à la seconde exacte de sa fin n'est plus actif). Tri : Perturbation avant Information, puis ligne (tri naturel des codes), puis identifiant. Canal inconnu ou absent : Information.
- Réponse invalide : une réponse 200 sans livraison, sans `ResponseTimestamp` exploitable, sans aucun message identifiable, ou avec une `ErrorCondition` (erreur serveur) lève une `TbmApiException` (classée « serveur ») et ne touche pas au cache. `Status: false` accompagné de messages n'est PAS une erreur : la vraie réponse du réseau (77 messages) le porte. Réponse vide avec `Status: false` et sans `ErrorCondition` : refusée **une fois** (cache conservé), acceptée à la 2e réponse vide consécutive (compteur en mémoire, remis à zéro dès qu'une réponse contient des messages) ; un jeu valide sans message, ou dont tous les messages sont échus, remplace le cache. Le mapping se fait hors du thread principal (répartiteur injectable) et les textes sont nettoyés une fois par message.
- Plafond : au plus une récupération toutes les 5 min (mesurée sur la date écrite en base, donc aussi après un redémarrage), sauf `force` (tirer pour rafraîchir) ; après un échec, pas de nouvelle tentative automatique avant 30 s (mesurés depuis la FIN de la requête) ; même avec `force`, deux requêtes ne sont jamais séparées de moins de 5 s. `AlertRefreshLauncher` limite à une actualisation en vol par écran (E1, E3 et E4 passent par le même assistant). Échec (réseau, serveur, stockage) : dernier cache conservé, résultat `AlertRefreshResult.Failed`. L'annulation n'est jamais avalée.
- Mêmes déclencheurs que les passages (ouverture de E1 / de E3 / de E4, tirer pour rafraîchir), dans des coroutines séparées : l'échec des messages n'affecte ni l'actualisation ni l'affichage des passages, et inversement.
- Nettoyage des textes (`cleanAlertText`) : texte brut uniquement, jamais de rendu HTML ni de lien. Retire les balises (`<br>` et `</p>` deviennent des retours à la ligne), décode les entités courantes, retire les caractères de contrôle et de format invisibles (zéro-largeur, marques bidirectionnelles), normalise `\r\n`, tabulations et espaces (les espaces insécables du français sont conservés), une seule ligne vide entre paragraphes, titre sur une ligne, troncature à 300 caractères (court) / 4 000 (long) avec « … ».
- E1 : icône d'avertissement (perturbation) ou d'information (seule) à droite de chaque favori dont la ligne a un message actif ; un appui ouvre E3 ; la description TalkBack du favori ajoute « perturbation en cours » / « information en cours » (l'indicateur n'est pas une cible TalkBack distincte : l'action de la ligne ouvre le même écran). Action « Perturbations » dans la barre supérieure avec le nombre de perturbations actives sur les lignes des favoris (messages distincts).
- E3 : section « Perturbations et informations » de la ligne (canal en icône + libellé, texte court, fin de validité « jusqu'au 31/12 », texte long dépliable). « Aucun message » n'est affiché qu'après une première récupération réussie.
- Fraîcheur : au-delà de 15 min, E1 et E3 affichent en grisé « Messages mis à jour il y a X » ; E3 dit « Aucune perturbation connue (dernière mise à jour il y a X) » quand les données sont anciennes ; si le cache a plus de 24 h, les messages sans fin de validité sont ignorés pour les indicateurs de E1 et la section de E3 (E4 les garde, avec le bandeau « données anciennes »). E3 place la section avant les passages quand une perturbation est active, après sinon.
- E4 (`alerts`) : **une carte par message** avec la ligne « Lignes : 1, 7, 460 (+60) » (trois codes au plus, lignes des favoris d'abord puis tri naturel). Mode favoris : seulement les messages touchant un favori, et seulement les lignes favorites listées. Mode réseau (interrupteur « Toutes les lignes du réseau ») : section « Messages concernant plusieurs lignes » pour les messages de 4 lignes ou plus, puis groupes par ligne (favorites d'abord) pour les autres. Ligne absente du référentiel : code déduit de l'identifiant (`bordeaux:Line:460:LOC` donne « 460 », « Ligne 460 (hors référentiel) »), sinon l'identifiant brut. États : jamais chargé, aucun favori, aucune perturbation sur vos lignes ; bandeau hors ligne / erreur serveur / données anciennes (plus de 15 min) avec l'âge de la dernière récupération réussie ; tirer pour rafraîchir. Le compteur d'E1 reste le nombre de messages distincts en perturbation sur les lignes des favoris.

## Tests

```
cd app
./gradlew testDebugUnitTest
```

Tests JVM uniquement (aucun émulateur) : parsing des réponses de `../specs/exemples/` (lues via la propriété système `tbmieux.examples.dir`, définie par Gradle), DAO Room avec Robolectric (mode SQLite `LEGACY`, SDK 34 fixé dans `src/test/resources/robolectric.properties`), dépôts avec MockWebServer, migrations Room 1 vers 2, 2 vers 3, 3 vers 4 et 1 vers 4 (base ancienne fabriquée depuis `schemas/.../N.json`, propriété `tbmieux.schemas.dir`, puis ouverte avec les migrations de production), DAO et cache des passages et des perturbations, règles de temps (`DeparturePresenter`), `RefreshDepartures` (faux dépôts, parallélisme, annulation), `RefreshAlerts`, nettoyage des textes et mapping de `general-message`, réponses invalides sans effet sur le cache (serveur simulé + Room réel), textes et description vocale, résolveur de direction, tri naturel, regroupement des zones, tests d'interface Compose sous Robolectric (mode graphique LEGACY : le mode NATIVE est inutilisable ici, `nativeruntime` étant exclu ; dépendances `ui-test-junit4` et `ui-test-manifest`), test de bout en bout sur `/tmp/msg.json` s'il existe, ViewModels (Turbine, faux dépôts et `TestClock` dans `src/test/.../testutil` : l'horloge de test doit être avancée avec le temps virtuel des coroutines ; ne pas utiliser `advanceUntilIdle()` pendant que le ticker est collecté). Chaque nouvelle version de schéma Room doit ajouter sa migration dans `TbmDatabase.MIGRATIONS` et son test. Au premier lancement, Robolectric télécharge les jars `android-all` (~150 Mo chacun) depuis Maven Central.

Le test « données réelles complètes » lit des copies hors dépôt (`/tmp/lines.json`, `/tmp/stops.json`, `/tmp/msg.json`, `/tmp/mon.json` ; `/tmp/msg.json` sert aussi au test de mapping des 77 messages) et est ignoré si elles sont absentes ; aucun test n'appelle l'API TBM réelle. Rapports : `app/app/build/reports/tests/testDebugUnitTest/index.html`.

## APK

L'APK debug est produit dans `app/app/build/outputs/apk/debug/app-debug.apk`. La CI GitHub Actions le publie en artefact (`tbmieux-debug-apk`) à chaque push et pull request.
