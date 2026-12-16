# 05 — Architecture et pile technique

## Organisation du dépôt

```
TBMieux/
├── specs/            # spécifications (ce dossier) + exemples/ de réponses API réelles
├── app/              # code de l'application : racine du projet Gradle
│   ├── settings.gradle.kts
│   ├── build.gradle.kts
│   ├── gradle/libs.versions.toml   # catalogue de versions
│   └── app/          # module Android :app (nom standard d'Android Studio)
├── .github/workflows/              # CI
└── README.md
```

Ouvrir `app/` dans Android Studio ; la CI lance Gradle depuis `app/`.

## Pile

| Domaine | Choix | Raison |
|---|---|---|
| Langage | Kotlin | Standard Android, requis par Glance/Compose |
| UI de l'app | Jetpack Compose + Material 3 | Moderne, couleurs dynamiques |
| Widgets | Jetpack Glance (App Widget) | Widgets Android modernes, tailles réactives |
| Travail différé | WorkManager | Rafraîchissement périodique et ponctuel |
| Stockage | Room (référentiels, favoris, configuration des widgets) + DataStore (préférences) | Requêtes de recherche sur ~5 000 arrêts ; intégrité des favoris |
| Réseau | OkHttp + Retrofit + kotlinx.serialization | Simple, testable avec MockWebServer |
| Temps | `java.time` (`Instant`, `ZoneId Europe/Paris`) | Pas de bibliothèque supplémentaire |
| Injection | Conteneur manuel dans la classe `Application` | Projet à un module : éviter la complexité de Hilt/Koin |
| Tests | JUnit, Turbine, MockWebServer, jeux de données `specs/exemples/` | Voir ci-dessous |

Cible : `compileSdk = 35`, `targetSdk = 35`, **`minSdk = 31`** (Android 12). Le téléphone du propriétaire est un Redmi Note 13 dont la version d'Android (13, 14 ou 15 selon la mise à jour HyperOS reçue) n'est pas confirmée : un `minSdk` à 35 pourrait empêcher l'installation. Les widgets Glance fonctionnent dès Android 12. Chaîne validée dans l'environnement de travail cloud : Gradle 8.14, AGP 8.7.3, Kotlin 2.0.21 (un APK Compose minimal a été compilé avec succès le 2026-12-15). Les versions exactes seront figées dans `libs.versions.toml` et mises à jour à l'ouverture du projet.

Identifiant d'application provisoire : `dev.karmakat.tbmieux` (**à confirmer**, voir 07 : il ne pourra plus changer après une éventuelle publication).

## Couches (un seul module, séparation par paquets)

```
data/    api/ (Retrofit, DTO)  db/ (Room : entités, DAO)  repository/
domain/  modèles (Favorite, Stop, Line, Departure, Alert) + règles de calcul des temps
ui/      écrans Compose (favoris, ajout, détail, perturbations, réglages) + ViewModels
widget/  TbmieuxWidget (Glance), écran de configuration, actions (rafraîchir, ouvrir)
work/    workers WorkManager (rafraîchissement des passages, mise à jour des référentiels)
```

Règles :
- `domain` ne dépend ni d'Android ni de la couche réseau (tests unitaires rapides).
- Les DTO de l'API ne sortent pas de `data` ; la conversion produit des modèles `domain`.
- **Une seule source de vérité** pour les passages : le cache en base. L'application et les widgets lisent le cache ; seuls le dépôt de données et les workers l'écrivent.

## Modèle de données (Room)

- `Line(lineRef PK, code, name)` et `LineDirection(lineRef, directionRef, label)`.
- `StopArea(areaRef PK, name, normalizedName)` et `StopPoint(stopPointRef PK, areaRef, name, lat, lon)` ; `StopPointLine(stopPointRef, lineRef)`.
- `Favorite(id PK, stopPointRef, lineRef, directionRef, stopName, lineCode, directionLabel, position, createdAt, obsolete)` ; contrainte d'unicité sur (`stopPointRef`, `lineRef`, `directionRef`).
- `WidgetConfig(appWidgetId, favoriteId, position)`.
- `DepartureCache(stopPointRef, lineRef, directionRef, journeyRef, expectedAt, aimedAt, directionName)` (table `departure_cache`) et `StopFetch(stopPointRef, responseAt, fetchedAt)` (table `stop_fetch`, âge de la donnée par arrêt, y compris « arrêt interrogé sans passage ») ; purge des passages échus (> 2 min). Le cache conserve **toutes les directions** des lignes favorites à un arrêt (nécessaire au signalement « sens à vérifier ») ; le filtre par direction se fait à l'affichage.
- `AlertCache(messageId, version, channel, lineRef, shortText, longText, validUntil, fetchedAt)` (table `alert_cache`, une ligne par couple message/ligne, **tout le réseau** en cache, filtrage à l'affichage) et `alert_fetch(id=1, fetchedAt, responseAt)` ; plafond d'actualisation 5 min (5 s minimum même en forçage, 30 s avant nouvelle tentative après échec).
- Migrations Room versionnées dès le départ (les favoris de l'utilisateur ne doivent jamais être perdus lors d'une mise à jour).

## Flux de données

1. **Référentiels** : au premier lancement puis hebdomadaire, `ReferentielWorker` télécharge `lines-discovery` et `stoppoints-discovery` et alimente Room.
2. **Passages** : `RefreshWorker` (périodique + ponctuel) regroupe les favoris par arrêt physique, interroge `stop-monitoring`, écrit `DepartureCache`, puis demande la mise à jour des widgets concernés.
3. **Perturbations** : même worker, une requête `general-message` par actualisation, filtrée sur les lignes des favoris.
4. **Affichage** : lecture du cache + calcul des minutes restantes avec l'horloge de l'appareil (règles de 02 et 03).

## Sécurité et confidentialité

- Permissions de l'application : `INTERNET` (normale, sans demande) et, depuis C3 (v0.13.0), `ACCESS_COARSE_LOCATION` et `ACCESS_FINE_LOCATION`, **demandées à l'exécution seulement quand l'utilisateur touche « Ma position » sur la carte**, jamais au lancement ni à l'ouverture de la carte. Une seule position ponctuelle (`LocationManager`, sans Google Play Services), jamais de suivi continu, jamais en arrière-plan (`ACCESS_BACKGROUND_LOCATION` n'est jamais déclarée), gardée en mémoire le temps de l'écran de la carte, **jamais stockée ni envoyée**. Aucun accès aux contacts/fichiers. Le manifeste fusionné contient en plus des permissions normales ajoutées par WorkManager/AndroidX (`ACCESS_NETWORK_STATE`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`), sans demande à l'utilisateur.
- Trafic HTTPS uniquement (`cleartextTrafficPermitted=false`).
- Aucun compte, aucune télémétrie, aucune bibliothèque de publicité ou d'analytique.
- `allowBackup` : à décider (sauvegarder les favoris est utile, mais à valider côté confidentialité) ; par défaut, désactivé tant que non tranché.
- La clé d'API open data est publique ; elle peut figurer dans le code source.

## Qualité et automatisation

- **CI GitHub Actions** (à chaque PR) : compilation, tests unitaires, lint, publication de l'**APK debug en artefact** pour installation manuelle.
- **Tests unitaires** : parsing des quatre réponses à partir de `specs/exemples/`, règles de calcul des temps (minutes, écart, bascule en heure absolue, fuseau horaire, passage de minuit), regroupement des requêtes par arrêt, filtrage par direction, résolution des libellés de direction.
- **Tests de base de données** : migrations, unicité des favoris, recherche insensible aux accents.
- **Tests d'interface** : captures de référence Compose sans émulateur (Roborazzi/Paparazzi) pour les écrans de l'application — *optionnel, à évaluer en S2/S3*.
- **Widgets** : Glance se teste mal automatiquement ; vérification manuelle sur appareil (installation de l'APK de la CI) avec liste de contrôle dans 06.
- Aucun test automatique sur appareil/émulateur en v1 (coût élevé pour un gain limité sur ce périmètre).
- Build **release** : minification R8 activée ; signature de release configurée uniquement le jour où une release est nécessaire (clé stockée **hors du dépôt**). Le keystore **debug** (`app/app/debug.keystore`) est en revanche commité volontairement : il n'est pas secret et garantit que les APK debug successifs de la CI se mettent à jour par-dessus les précédents sans désinstallation (donc sans perte des favoris).
