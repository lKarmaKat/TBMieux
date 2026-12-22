# app/CODE.ai.md — carte du code pour les agents

Écrit pour les agents. Pour comprendre le code, lire ce fichier, pas `app/README.md` (qui ne contient que la compilation et les tests). Le détail de chaque tranche est dans `specs/tranches/`.

- Racine du code : `app/app/src/main/java/dev/karmakat/tbmieux/` (noté `tbmieux/` ci-dessous).
- Version de l'app : 0.21.0 (`app/app/build.gradle.kts`). Base Room : version 8 (`data/db/TbmDatabase.kt`).

## Paquets

| Paquet | Contenu | Fiches |
|---|---|---|
| `tbmieux/` | `TbmieuxApplication`, `AppContainer` : injection manuelle (OkHttp, Retrofit, Room, DataStore, dépôts, horloge, fournisseur de position) | toutes |
| `data/api` | `TbmApi` (Retrofit, SIRI Lite ; endpoints dans le fichier), `TbmApiFactory` (intercepteurs, une nouvelle tentative, délais de 10 s), `VehiclePositionsApi` (GTFS-RT, protobuf), `TbmApiException`, `DemoApiInterceptor` (build debug), `dto/` (kotlinx.serialization, tolérant) | S1, S4, S9b |
| `data/mapper` | DTO vers domaine, domaine vers entités Room (`EntityMapper`, `TripMapper`, `EstimatedTimetableMapper`…) | S1, S9a |
| `data/db` | Room version 8 : référentiel, favoris, cache des passages et des messages, trajets, configuration des widgets, horaires GTFS (`GtfsDao`). Migrations `MIGRATION_1_2` à `MIGRATION_7_8` dans `TbmDatabase.kt`. Schémas exportés dans `app/app/schemas/` | S1, S7, S9a, C1, C2 |
| `data/repository` | `ReferentielRepository`, `DepartureRepository`, `AlertRepository`, `RoomFavoriteRepository`, `RoomWidgetConfigRepository`, `RoomTripRepository`, `EstimatedTimetableRepository` (cache mémoire de 60 s), `VehiclePositionRepository` (cache mémoire de 15 s), `GtfsRepository` (téléchargement du GTFS), `GtfsTimetableRepository` (horaires), `StopCatalogRepository` (recherche d'arrêts) | S1 à S4, S9b, C1, C2 |
| `data/gtfsrt` | `VehiclePositionsDecoder` : décodeur protobuf minimal des positions de véhicules (sans dépendance) | C5 |
| `data/gtfs` | Lecture du GTFS : `GtfsParser`, `Csv`, `TimeProfileCodec`, `GtfsTimetableBuilder`, `PolylineCodec`, `DouglasPeucker` | C1, C2 |
| `data/location` | `AndroidLocationProvider` : position ponctuelle, sans Google Play Services | C3 |
| `domain` | Modèles purs Kotlin, sans Android : `Favorite`, `Trip`, `TripCalculator` (calcul des itinéraires), `DeparturePresenter` (règles d'affichage des temps), `AlertRules`, `WidgetState` / `WidgetStateBuilder`, `DirectionResolver`, `LineColors`, `LineGrid`, `GtfsTimetable`, `SheetTimetable`, `TripMap`, `ComputeTripResults`, `ConvertFavoritesToTrips`, `DelayedDepartures`, `SwitchableClock` (horloge injectable), `VehiclePosition` (`VehicleFeed`, `visibleFor`) | S3, S4, S8, S9a, S9b, C2, C4, S10 |
| `work` | WorkManager : `ReferentielWorker` et `ReferentielScheduler` (tous les 7 jours), `WidgetRefreshWorker`, `WidgetRefresher`, `WidgetScheduler`, `GtfsWorker` et `GtfsScheduler` (tous les jours) | S1, S5, C1 |
| `widget` | Glance : `TbmieuxWidget` (favoris, tailles compact, moyen, grand : `WidgetContent`, `WidgetListContent`), `WidgetConfigActivity`, `TripsWidget` (widget des trajets), `WidgetRedrawObserver`, `BatteryOptimizationHelper`, `UnlockRefresh` | S5, S6, S8, S9b |
| `ui/navigation` | `TbmNavHost` : destinations E1 à E5, favoris, trajets, carte | S2 |
| `ui/favorites`, `ui/add`, `ui/detail`, `ui/alerts`, `ui/settings` | E1 (favoris), E2 (ajout), E3 (détail d'un favori), E4 (perturbations), E5 (réglages) | S2 à S4, S7 |
| `ui/trips` | « Mes trajets », édition, détail, carte d'un trajet, grille de choix de ligne (`LineGridSheet`) | S9a, S9b, C4, S10 |
| `ui/map` | Carte MapLibre (`MapScreen`, `MapViewModel`, `MapLibreSurface` : vue native, non testée automatiquement), page d'arrêt (`StopPage`, `CoursePanel`), volet des arrêts à deux onglets « Proches » / « Dans la zone » (`NearbyPanel`, `NearbyStopCard` : carte d'arrêt) | C1 à C3, C6 à C8 |
| `ui/common` | Composants partagés : `LineBadge`, `DepartureTimeView`, `DepartureTextFormatter`, `AlertTextFormatter`, `UnavailableNotice` | S3, S4, S8 |

## Où vit chaque fonctionnalité

| Fonctionnalité | Code principal | Fiche |
|---|---|---|
| Favoris : ajout, suppression, réordonnancement | `ui/favorites`, `ui/add`, `RoomFavoriteRepository` | S2 |
| Recherche d'arrêt, ajout par ligne | `ui/add`, `StopCatalogRepository`, `domain/StopSearch` | S2, S7 |
| Prochains passages | `domain/RefreshDepartures` (`refreshQuays`, verrou par quai), `domain/DepartureSource.kt` (`DelayScopedDepartureSource`, `mergeCachedDelays`), `domain/DeparturePresenter`, `DepartureRepository`, `data/db/DepartureCacheDao` | S3 |
| Perturbations | `domain/RefreshAlerts`, `domain/AlertRules`, `domain/AlertText`, `AlertRepository`, `ui/alerts` | S4 |
| Widget compact et rafraîchissement | `widget/TbmieuxWidget`, `work/WidgetRefresher`, `work/WidgetScheduler`, `domain/WidgetState` | S5 |
| Widgets moyen et grand, plusieurs favoris | `widget/WidgetListContent`, `widget/WidgetConfigActivity` | S6 |
| Favoris obsolètes | `ReferentielDao.replaceAll`, `ui/favorites` | S7 |
| Couleurs des lignes | `domain/LineColors` (table de repli), `ui/common/LineBadge` ; couleurs officielles du GTFS telles quelles, texte blanc, mêmes en sombre | S8, S10, C10 |
| Forme des pastilles (mode de ligne) | `domain/LineMode` (`route_type`), `ui/common/LineBadge` (`LocalLineModes`, fourni par `TbmNavHost`) | C10 |
| Marqueurs d'arrêt, tracés des trams, ligne sélectionnée | `domain/MapMarkers` (`stopMarkers`, `lineStopsOf`, `lineRingsOf`), champs `markers` / `tramTraces` / `line` de `MapSurfaceModel`, images `ui/map/MapMarkerImages` ; palette fixe `TbmMapTheme` (`ui/theme`) | C10 |
| Trajets : édition | `ui/trips/TripsScreen`, `TripEditScreen`, `TripEditViewModel`, `domain/Trip` | S9a |
| Calcul des itinéraires | `domain/TripCalculator`, `domain/ComputeTripResults`, `EstimatedTimetableRepository` | S9b |
| Détail d'un trajet | `ui/trips/TripDetailScreen`, `TripDetailViewModel`, `TripDetailPresenter` | S9b |
| Widget des trajets | `widget/TripsWidget`, `widget/TripsWidgetModel`, `domain/TripResultsStore` | S9b |
| Conversion des favoris en trajets | `domain/ConvertFavoritesToTrips` (applicative, sans migration) | S9b |
| Carte et fiche d'arrêt | `ui/map` ; couples ligne/sens et quai de la zone qui porte chacun (`assignQuays`, C9 : la fiche passe sur ce quai, `StopSheet.quayOf` / `passagesFor`) : `domain/StopCouples.kt`, lignes de direction d'une carte d'arrêt : `domain/StopRows.kt` | C1, C2, C6, C9 |
| Page d'arrêt (C11) | `ui/map/StopPage` : ouverte directement au toucher d'un arrêt, cartes qui défilent par-dessus la carte (`nestedScroll`). Une ligne : page de ligne (« Prochains passages », « Tous les horaires », info trafic) ; plusieurs : liste par passage, `StopSheet.linePage` / `showsLine` / `severalLines`, retour `MapViewModel.leavePage`. Cadrage `framePage`. Actualisation seule au délai des Réglages après la fin de chaque lecture (`MapViewModel.livePage` ; tracés des trams : `loadTraces`, sur `GtfsLookup.changes`), aucun bouton rafraîchir hors widgets). Clavier et focus de la recherche fermés à l'ouverture (`MapScreen.dismissSearch`) | C11 |
| Position et arrêts proches | `data/location/AndroidLocationProvider`, `ui/map/NearbyPanel` (en-tête : deux onglets `Role.Tab`, repère `heading`, zone vive du cran), `ui/map/NearbyStopCard` (carte d'arrêt : nom, distance, lignes de direction, passages) ; **Onglet « Proches »** : sans position, texte et bouton « Activer la géolocalisation » (`NearbyLocatePrompt` dans `MapScreen` ; `LocateActions.onLocate`, ou `onOpenAppSettings` après un refus définitif ; au retour des réglages avec permission accordée, `MapViewModel.onLocationPermissionAvailable` rétablit l'état) ; aucune liste ni passage, pastille sans nombre ; avec position (« Ma position » bascule sur cet onglet) : `UserNearbyContent`, arrêts à 300 m au plus (`NearbyDefaults.RADIUS_METERS`, quai par quai avant le regroupement, 12 groupes), sans passage ; seams de test : `MapViewModel(nearbyRadiusMeters)`, `AppContainer.nearbyRadiusOverride`. **Onglet « Dans la zone »** : `ZoneContent` (`MapUiState.zone`, `zoneTruncated`, `visibleBounds`, `nearbyTab`) ; `zoneGroups` et `GeoBounds` (`domain/MapModels.kt` : bounds incluses, 30 groupes, tri par distance au centre, pas de rayon autour du centre ; un quai ne rejoint un groupe de même nom qu'à 300 m ou moins du quai le plus proche de ce groupe) ; la carte rapporte centre, zoom et bounds en un seul appel (`MapSurfaceCallbacks.idle` / `onMapIdle` -> `MapViewModel.onCameraIdle`) ; sous le zoom 14 : message `map_zoom_hint`, pas de liste ; au-delà de 8 groupes : « Touchez l'arrêt pour les passages ». **Passages et boucle** : seul l'onglet « Dans la zone » charge des passages (8 premiers groupes, `MapViewModel.startNearbyRows`, `MapUiState.nearbyRows`/`nearbyPending`, `RefreshDepartures.refreshQuays`) ; la boucle de 30 s n'est active que si l'onglet de la zone est choisi, le cran est mi-hauteur ou plein, l'écran au premier plan et aucune page d'arrêt ouverte (`nearbyVisible`, `setNearbyForeground`) ; la position de l'utilisateur n'y change rien ; les lignes lues sont gardées sous le zoom 14 ; `openNearbyPassage` lit la zone ; pas de bouton ↻ ni « màj » (widget seulement). `nearby` / `nearbyCenterGroups` (centre de la carte) sont encore calculés mais plus affichés (code conservé, tests `MapViewModelTest`/`MapNearbyRadiusViewModelTest`). Tests : `showWholeZone` (`testutil/MapFakes.kt`), `showZone()` des tests de câblage ; captures : `screenshots/MapScreenshots` (`carte-5`, `carte-6` sur « Dans la zone », `carte-7-proches-sans-position`), écarts avec la maquette dans la fiche C7 (T8) | C3, C7, C8 |
| Carte des trajets | `ui/trips/TripMapScreen`, `TripMapViewModel`, `TripMapPresenter`, `domain/TripMap` | C4 |
| Choix de la ligne en grille | `ui/trips/LineGridSheet`, `domain/LineGrid` | S10 |
| Position des bus | `data/api/VehiclePositionsApi`, `data/gtfsrt`, `VehiclePositionRepository`, `domain/VehiclePosition` ; `AppContainer.vehiclePositions` (seam `vehiclePositionSourceOverride`) ; boucle de 20 s `ui/map/BusLoop`, état `BusLayer` dans `MapUiState.buses` (couple de la page de ligne ; arrêtée sur la liste d'un arrêt à plusieurs lignes, détail de course, mode choisir, arrière-plan via `setNearbyForeground`) et `TripMapUiState.buses` (étapes de l'itinéraire affiché ; `onScreenStarted` / `onScreenStopped`) ; affichage : marqueurs `BusMarker` (`MapSurfaceModel.buses`, `busBubble` ; couches natives en dernier dans `MapLibreSurface`), toucher `onBusTapped` -> `BusLoop.tap`, texte et bulle `ui/map/BusUi` (`BusStatus` dans la page et la feuille du trajet), aucune animation ; tests : `MapBusLoopViewModelTest`, `TripMapViewModelTest`, `app/BusMapWiringTest`, `testutil/VehicleFakes.kt` ; capture `carte-8-fiche-bus` | C5 |
| Horaires GTFS | `data/gtfs`, `GtfsTimetableRepository`, `work/GtfsWorker` | C1, C2 |
| Retard et « à l'approche » | `domain/DelayedDepartures` (`DelayedDepartureSource` : retards limités aux lignes favorites), `domain/DepartureSource.kt` (`mergeCachedDelays`), `domain/DeparturePresenter`, `ui/common/DepartureTextFormatter` | correctifs (v0.17.1) |
| Actualisation au déverrouillage | `widget/UnlockRefresh`, `TbmieuxApplication` | S8 |
| Mode démo (build debug) | `data/api/DemoApiInterceptor`, `app/app/src/debug/` | transverses |

## Règles à respecter partout

- Horloge injectable (`SwitchableClock`, `java.time.Clock`), fuseau Europe/Paris ; aucun `now()` direct dans la logique.
- Ne jamais avaler `CancellationException` ; rien de bloquant sur le thread principal.
- Une réponse invalide de l'API ne vide jamais le cache.
- Room : une migration versionnée à chaque changement de schéma, schéma exporté, test de migration. Jamais de migration destructive : les favoris doivent survivre aux mises à jour. Les migrations s'ajoutent dans `TbmDatabase.MIGRATIONS`.
- Règles R8 propres au projet : `app/app/proguard-rules.pro`.
- Textes dans `res/values/strings.xml` ; accessibilité TalkBack (`clearAndSetSemantics`, cibles d'au moins 48 dp).
- Tester le câblage : tout clic qui mène à un effet a un test `*WiringTest` qui passe par le vrai `TbmNavHost`.
- Les tests n'appellent jamais l'API TBM réelle (`NoRealNetworkGuardTest` l'interdit) ; ils lisent `specs/exemples/`.
- Rien d'Android dans `domain/`.

## Pièges de test

- Un ticker infini collecté dans un ViewModel fait que `runTest` ne finit jamais. Arrêter la collecte dans un `finally`, ne pas appeler `advanceUntilIdle()` pendant qu'un ticker tourne, et utiliser `tickMillis <= 0` en test.
- Fuite d'exceptions entre tests : une exception de coroutine non capturée est rapportée au `runTest` suivant du processus (`UncaughtExceptionsBeforeTest`), donc dans un test innocent. Cause supposée (coroutine qui échoue après la fin d'un test câblé, activité détruite), non reproduite. `MapNearbyPanelWiringTest` l'a montré par intermittence (comme `FavoriteMapWiringTest`, `TripsFlowUiTest`). La rule `testutil/UncaughtLeakRule` (`@get:Rule(order = 0)`, la rule Compose en `order = 1`) vide le looper puis relance l'exception dans le test fautif (elle attribue l'échec au bon test, elle ne corrige pas la coroutine fautive ; elle écarte au début de chaque test les exceptions héritées d'un autre test ; angle mort : une exception avant tout `runTest` va au handler du thread) ; appliquée à `MapNearbyPanelWiringTest` et `MapNearbyPassageWiringTest`.
- Rayon des arrêts proches : les tests de câblage au scénario étalé sur des kilomètres lèvent le rayon avec `container.nearbyRadiusOverride = Int.MAX_VALUE` (remis à `null` en nettoyage) ; les tests de modèle de vue passent `nearbyRadiusMeters = Int.MAX_VALUE`, sauf `MapLocationViewModelTest` et `MapNearbyRadiusViewModelTest`, qui attendent le rayon réel.
- Boucle du volet « Proches » : tout test qui passe `nearbyRefreshInterval` doit refermer le volet (`setNearbyDetent(Collapsed)`) dans un `finally`, et ne jamais appeler `advanceUntilIdle()` (boucle infinie : `runTest` ne se termine plus, même sur un échec d'assertion) ; modèle : `loopTest` de `MapNearbyLoopViewModelTest`. `AppContainer.refreshDepartures` passe par `mapDepartureSourceOverride` (comme la fiche) : les tests de câblage peuvent compter les appels.
- Boucle des bus : un ViewModel construit avec `busRefreshInterval` (défaut `null` : pas de boucle) doit fermer la fiche (`closeSheet`) ou quitter l'écran (`onScreenStopped`) dans un `finally`, sans `advanceUntilIdle()`.
- Page d'arrêt : un arrêt à plusieurs lignes s'ouvre sur la liste ; toucher `coupleTag` avant de chercher horaires, favori ou « + Trajet ». Tests de câblage de la carte : écrire les passages dans le cache seulement une fois le panneau ouvert, car le démarrage de l'application purge les quais non favoris.
- Avancer `TestClock` avec le temps virtuel des coroutines.
- Noms de test : ni accent, ni « ; », ni « : ».
- Dans les tests Compose sous Robolectric, la condition d'un `waitUntil` doit appeler `waitForIdle()`.
- Sous Robolectric, le geste tactile réel n'atteint pas le panneau du bas : utiliser les actions sémantiques.
- Permissions : `ShadowApplication.grantPermissions` / `denyPermissions`, puis `onRequestPermissionsResult`.
- Mode graphique Compose sous Robolectric : LEGACY (le mode NATIVE ne marche pas ici). SDK 34 fixé dans `robolectric.properties`.
- Tests intermittents sous charge, connus : `TripsFlowUiTest`, `TripsNavigationWiringTest`, `TripDetailWiringTest`, un test de `WidgetWiringTest`, `MapNearbyPanelWiringTest`, `FavoriteMapWiringTest`. Ils passent seuls. `StartupGtfsTest` fait exception : lancé seul, il dépasse son délai de 20 s sur la machine de KarmaKat (aussi sur `dev` avant C10) ; dans la suite complète il passe le plus souvent. `MainActivityWiringTest` (E5 « cocher 1 minute... ») : observée une fois, non reproduite ; cause supposée : datastore partagé entre conteneurs, non prouvée.

## Pièges de build

- APK arm64 seul par défaut ; `-PtbmAllAbis` pour les autres ABI.
- MapLibre : initialiser MapLibre avant le client HTTP (`MapBootstrap`), sinon `NoClassDefFoundError` (v0.14.2). Version épinglée : 13.0.2, car les versions récentes exigent Kotlin 2.2.
- Le manifeste fusionné apporte des permissions et des `uses-feature` de MapLibre qu'il faut retirer ou remplacer (`ManifestTest` les vérifie).
