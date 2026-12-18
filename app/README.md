# app/

Code de l'application Android (projet Gradle). Voir [`../specs/05-architecture.md`](../specs/05-architecture.md).

## Compiler

Prérequis : **JDK 17** (celui fourni avec Android Studio convient) et le SDK Android (plateforme 35, build-tools 35.0.0, installés par Android Studio ou `sdkmanager`).

### Dans Android Studio (ou IntelliJ IDEA avec le plugin Android)

1. `File > Open`, choisir le dossier **`app/`** du dépôt (celui qui contient `settings.gradle.kts`, pas la racine du dépôt). Laisser la synchronisation Gradle se terminer (premier passage : téléchargement des dépendances, quelques minutes).
2. `Settings > Build, Execution, Deployment > Build Tools > Gradle` : « Gradle JDK » = 17.
3. Si le SDK n'est pas détecté, créer `app/local.properties` (ignoré par git) avec `sdk.dir=/chemin/vers/sdk`, ou définir `ANDROID_HOME`.
4. Variante `debug`, puis `Run` sur un émulateur (API 31 ou plus) ou un téléphone. L'APK ne contient que l'ABI arm64 (téléphones) : pour un émulateur x86_64, ajouter `-PtbmAllAbis` (`Settings > Gradle > Command-line options`, ou `gradle.properties` utilisateur).

### En ligne de commande

```
cd app
./gradlew assembleDebug testDebugUnitTest lintDebug
```

L'APK debug est produit dans `app/app/build/outputs/apk/debug/`.

### Mode démo hors ligne (build debug uniquement)

Pour voir l'appli sans appeler l'API TBM : ouvrir **Réglages**, section « Mode démo (version de test) », activer « Données de démonstration hors ligne », puis attendre la fin de la mise à jour des référentiels (le réglage la relance seul).

- Les réponses SIRI Lite viennent de `specs/exemples/` (copiées dans les assets debug à la compilation) ; leurs horodatages sont décalés sur l'heure courante, donc les passages sont « frais ».
- Arrêts disponibles : **Manège** et **Blancherie** (ligne 1), définis dans `app/src/debug/assets/demo/stoppoints-discovery.json`. Les passages de l'exemple servent n'importe quel arrêt demandé. Les perturbations sont celles de `general-message.json`.
- Le GTFS statique n'est pas téléchargé (refus 404) : l'extrait embarqué `specs/exemples/gtfs` sert de repli pour la carte et les horaires.
- Les tuiles de la carte (OpenFreeMap) ne passent pas par ce mode : sans réseau, le fond de carte reste vide.
- Désactiver l'interrupteur pour revenir aux vraies données (nouvelle mise à jour des référentiels). Le build release n'embarque ni ce code actif ni les exemples.

Sans mode démo, l'appli appelle l'API réelle (clé open data publique) : c'est possible aussi, avec modération.


## Tests

```
cd app
./gradlew testDebugUnitTest
```

Tests JVM uniquement (aucun émulateur) et **hermétiques** : `robolectric.properties` déclare `HermeticApplication` (sous-classe de `TbmieuxApplication` dont `AppContainer` reçoit un client OkHttp qui échoue localement, sans DNS ni connexion) ; les tests qui lancent la vraie `MainActivity`, le manifeste ou le conteneur n'atteignent donc jamais l'API TBM (`HermeticContainerTest`). Un run complet sous `strace -f -e trace=connect` n'a montré que des connexions en boucle locale. Contenu : parsing des réponses de `../specs/exemples/` (lues via la propriété système `tbmieux.examples.dir`, définie par Gradle), DAO Room avec Robolectric (mode SQLite `LEGACY`, SDK 34 fixé dans `src/test/resources/robolectric.properties`), dépôts avec MockWebServer, migrations Room 1 vers 2, 2 vers 3, 3 vers 4, 4 vers 5, 5 vers 6, 1 vers 4 et 1 vers 5 (base ancienne fabriquée depuis `schemas/.../N.json`, propriété `tbmieux.schemas.dir`, puis ouverte avec les migrations de production), DAO et cache des passages et des perturbations, règles de temps (`DeparturePresenter`), `RefreshDepartures` (faux dépôts, parallélisme, annulation), `RefreshAlerts`, nettoyage des textes et mapping de `general-message`, réponses invalides sans effet sur le cache (serveur simulé + Room réel), textes et description vocale, résolveur de direction, tri naturel, regroupement des zones, widgets (état pur `WidgetStateBuilder`, textes, composition Glance réelle avec `runGlanceAppWidgetUnitTest`, câblage bouton/clics/configuration/récepteur, planification et workers avec `work-testing`, activité de configuration, bandeau Xiaomi), tests d'interface Compose sous Robolectric (mode graphique LEGACY : le mode NATIVE est inutilisable ici, `nativeruntime` étant exclu ; dépendances `ui-test-junit4` et `ui-test-manifest`), test de bout en bout sur `/tmp/msg.json` s'il existe, ViewModels (Turbine, faux dépôts et `TestClock` dans `src/test/.../testutil` : l'horloge de test doit être avancée avec le temps virtuel des coroutines ; ne pas utiliser `advanceUntilIdle()` pendant que le ticker est collecté). Chaque nouvelle version de schéma Room doit ajouter sa migration dans `TbmDatabase.MIGRATIONS` et son test. Au premier lancement, Robolectric télécharge les jars `android-all` (~150 Mo chacun) depuis Maven Central.

Le test « données réelles complètes » lit des copies hors dépôt (`/tmp/lines.json`, `/tmp/stops.json`, `/tmp/msg.json`, `/tmp/mon.json` ; `/tmp/msg.json` sert aussi au test de mapping des 77 messages) et est ignoré si elles sont absentes ; aucun test n'appelle l'API TBM réelle. Rapports : `app/app/build/reports/tests/testDebugUnitTest/index.html`.


## APK

L'APK debug est produit dans `app/app/build/outputs/apk/debug/app-debug.apk`. La CI GitHub Actions le publie en artefact (`tbmieux-debug-apk`) à chaque push et pull request.


## Détail par tranche et carte du code

- Le détail de chaque tranche (périmètre, comportement livré, constats, points restants) est dans [`../specs/tranches/`](../specs/tranches/) : une fiche par tranche, plus `transverses.md` et `correctifs.md`.
- La carte du code (paquets, où vit chaque fonctionnalité, règles et pièges) est dans [`CODE.ai.md`](CODE.ai.md), écrite pour les agents.
- L'état d'avancement des tranches est dans [`../specs/06-plan-versions.md`](../specs/06-plan-versions.md).
