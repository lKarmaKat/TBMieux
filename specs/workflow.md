# Workflow de développement (implémentation, relecture, boucle de correction)

Ce document décrit comment TBMieux a été développé jusqu'à la v0.19.0 (tranches S0 à S10, carte C1 à C4) et comment reprendre la suite, avec les sessions Claude ou à la main dans VS Code. Il ne contient ni clé ni secret. La vérité fonctionnelle reste dans `specs/` (`06-plan-versions.md` pour l'état des tranches, `specs/tranches/` pour le détail de chaque tranche) et dans `app/CODE.ai.md` (carte du code).

## 1. Principe : une session par tranche

- Une **tranche** est un morceau vertical livrable (écran + données + tests + APK). Le découpage est dans `specs/06-plan-versions.md`.
- Chaque tranche se fait dans une **session neuve** pour que le contexte ne grossisse pas. En fin de tranche, la session met à jour les specs (état, écarts, points restants) pour que la suivante reparte de là.
- Au démarrage d'une session : lire l'état des tranches (`specs/06-plan-versions.md`), la fiche de la tranche (`specs/tranches/SX.md`), la carte du code (`app/CODE.ai.md`), `git log --oneline`, puis la spec de la tranche. Les autres fiches de `specs/tranches/` ne sont pas lues.

## 2. Les rôles et les modèles

| Rôle | Modèle | Effort | Ce qu'il fait | Ce qu'il ne fait pas |
|---|---|---|---|---|
| Coordinateur (session principale) | Sonnet 5.5 | par défaut | lit les specs, découpe la tranche, lance les agents, **vérifie lui-même**, met l'état des tranches (`06`) à jour, fusionne, pousse, envoie l'APK | n'écrit pas le gros du code |
| Agent d'implémentation | Sonnet 5.5 | **low** | branche `slice/sN-…` depuis `dev`, code + tests, commits atomiques en français | ne pousse jamais |
| Agent de relecture | Sonnet 5.5 | **medium** (escalade **high** si le changement est risqué) | relit la branche (diff, tests, câblage, accessibilité, captures), **liste les défauts** | ne corrige pas |

Règle : pas d'Opus, sauf problème réel que Sonnet n'arrive pas à résoudre. (Repères : agents lancés via l'outil Agent de Claude Code, `model: sonnet`, effort `low` pour l'implémentation, `medium` pour la relecture, `high` en escalade si la relecture porte sur un changement risqué : concurrence, migration de données, permissions, sécurité.)

## 3. Étapes d'une tranche

1. **Préparation** : lire les specs, créer `slice/sN-nom` depuis `dev`. Pour une tranche visuelle, prévoir les captures (voir §6).
2. **Implémentation** : l'agent code et teste, commits atomiques, sur la branche seulement. Le prompt rappelle les « leçons » du §5.
3. **Relecture** : un second agent (medium, high si risqué) relit la **même branche**, avec le diff, la spec, et pour l'interface les captures `specs/captures/comparaison/` (capture à gauche, maquette à droite). Il rend une liste numérotée de défauts, classés Bloquant / Important / Mineur.
4. **Boucle de correction** (voir §4).
5. **Vérification par le coordinateur** (voir §7) : build complet, nombre de tests relu dans les XML de résultats, lint lu en entier, signature et manifeste de l'APK.
6. **Specs** : l'implémenteur met à jour, dans son commit, la fiche de la tranche (`specs/tranches/SX.md` : constats, écarts, points restants) et `app/CODE.ai.md` si un paquet ou une fonctionnalité a changé. Le relecteur ne modifie rien : une doc absente ou fausse est un défaut. Le coordinateur met l'état dans `06-plan-versions.md` à la fusion, et ajoute après le test de KarmaKat les points « à vérifier sur appareil » dans la fiche.
7. **Fusion** : `git merge --ff-only slice/sN-… ` dans `dev`, puis `git push origin dev`.
8. **Livraison** : APK debug envoyé à KarmaKat avec un message court (nouveautés, quoi tester sur le Redmi Note 13 / HyperOS). Puis la session s'arrête.

## 4. La boucle entre implémentation et relecture

```
implémenter ──► relire (medium) ──► défauts ? ──non──► vérification du coordinateur ──► fusion
     ▲                               │oui
     └──── corrections (même agent, message de suite) ◄──┘
```

- La liste de défauts de la relecture repart **vers l'agent d'implémentation** (message de suite, il garde son contexte), pas vers un nouvel agent.
- Après correction, **seuls les points relevés sont re-relus** ; une nouvelle relecture complète n'a lieu que si les corrections sont larges.
- Les défauts non bloquants que l'on choisit de ne pas corriger sont **écrits dans les specs** (« points restants »), pas oubliés.
- Si la vérification du coordinateur échoue (build, tests, lint), retour à l'agent d'implémentation avec la sortie exacte de l'erreur. Rien ne s'affirme « réussi » sans avoir été exécuté.
- Les ratés de l'agent d'implémentation sont corrigés tout de suite et signalés clairement à KarmaKat, sans détour.
- Après livraison, KarmaKat teste sur téléphone ; ses retours donnent des versions correctives (0.14.1 à 0.14.3, 0.15.1 à 0.15.6, 0.17.1, 0.18.x), faites en session courte avec le même cycle allégé.

### Consigne à donner au relecteur

L'agent `relecteur-android` (`.claude/agents/`) ne lit pas ce paragraphe : c'est au coordinateur de le suivre.

- Lui donner la base de comparaison, la branche, le chemin de la spec et le point d'attention. Ne jamais coller le diff dans sa consigne.
- Effort `medium` par défaut ; passer à `high` seulement pour un changement risqué (concurrence, migration de données, permissions, sécurité).
- Ne pas ouvrir de second tour pour relire ce qu'il a déjà relu : corriger à partir de ses constats.

## 4 bis. Escalade, garde-fous et découpage (repris de l'ancien plan 06)

### Découpage d'une tranche

Au début de la tranche, 5 à 10 tâches courtes (une case à cocher chacune) dans la description de la PR, avec pour chaque tâche : fichiers concernés, comportement attendu, critère de réussite.

Chaque tâche suit le cycle du §4 : un agent d'implémentation (low) traite une seule tâche, un agent de relecture (medium, high si risqué), distinct, relit uniquement son diff. La CI passe avant la revue. Deux allers-retours au maximum par tâche avant escalade.

### Escalade vers Opus

Opus n'est utilisé **que s'il y a un problème**, c'est-à-dire :
- une tâche non résolue après deux allers-retours implémentation/revue ;
- un défaut de conception que la revue juge structurel (et non un simple bug) ;
- un blocage technique sans cause identifiée après diagnostic (ex. comportement inexpliqué de Glance/WorkManager).

Chaque escalade est **signalée explicitement** dans la PR (raison, tâche concernée) pour que le surcoût reste visible. Sans problème, aucun appel à Opus.

### Garde-fous de coût

- Chaque agent repart sans mémoire : on lui donne un contexte **minimal et précis** plutôt que tout le dépôt.
- Les agents travaillent sur des tâches **petites** ; une tâche trop grosse est redécoupée avant d'être implémentée.
- La CI et les tests sur données réelles (`specs/exemples/`) servent de preuves ; on évite les longues explications en langage naturel.
- Pas de requêtes répétées à l'API réelle depuis les sessions : les tests s'appuient sur les échantillons.

## 5. Leçons à répéter dans chaque prompt d'agent

- Horloge **injectable**, fuseau Europe/Paris ; aucun `now()` direct dans la logique.
- Ne jamais avaler `CancellationException` ; rien de bloquant sur le thread principal.
- Une réponse invalide **ne vide jamais le cache**.
- Migrations Room versionnées, schéma exporté, test de migration ; jamais de migration destructive.
- Textes dans `strings.xml` ; accessibilité TalkBack (`clearAndSetSemantics`).
- **Tester le câblage** : tout lien clic → effet a un test (voir §8).
- Lire le rapport lint en entier. Ne jamais affirmer qu'une commande a réussi sans l'avoir lancée.
- Les tests n'appellent jamais l'API TBM réelle (`NoRealNetworkGuardTest` l'interdit) ; ils lisent `specs/exemples/`.

## 6. Captures et comparaison aux maquettes

Pour toute tranche d'interface, la relecture reçoit les captures. Outils et commandes dans `specs/captures/README.md` : `recordRoborazziDebug` (références versionnées dans `specs/captures/reference/`), rendu des maquettes HTML (`scripts/captures/render-mockups.js`), comparaison côte à côte (`scripts/captures/compare.py`). Limites : fond de carte aplat, widgets moyen/grand en mode statique, couleurs dynamiques non représentatives. Le rendu réel reste jugé par KarmaKat sur son téléphone.

## 7. Vérifications obligatoires avant fusion

Depuis `app/` (JDK 17, `ANDROID_HOME` défini) :

```
./gradlew assembleDebug assembleRelease testDebugUnitTest lintDebug --no-daemon --rerun-tasks
```

(`--offline` une fois le cache rempli, voir §9.) Puis relire :
- le **nombre de tests** dans `app/app/build/test-results/testDebugUnitTest/*.xml` (échecs, ignorés) ;
- le **rapport lint** en entier (`app/app/build/reports/`) : 0 erreur ;
- l'**APK** : signature (debug) et manifeste (permissions : `INTERNET`, plus la localisation seulement pour la carte ; `allowBackup=false`, trafic en clair interdit).

Règles de dépôt : pousser **uniquement `dev`**, jamais de force push, jamais de suppression de branche ni de réécriture d'historique, **`main` n'est jamais touchée** (KarmaKat fusionne `dev` dans `main`). Aucun secret dans le dépôt (clé de signature release jamais ; la clé publique open data TBM et `debug.keystore` ne sont pas des secrets). Pas de pull request depuis le bac à sable : donner un lien de comparaison.

## 8. Ratés observés dans l'historique

- **Câblage non testé** : en S3, « tap sur un favori n'ouvre plus le détail » est passé inaperçu faute de test. Depuis, tests de câblage systématiques (`*WiringTest`, passant par le vrai `TbmNavHost`).
- **Horloges** : dérive entre horloge serveur et réception, âge des données. Corrigé par l'horloge injectable et un présentateur robuste (`DeparturePresenter`). Piège de test : avancer `TestClock` avec le temps virtuel des coroutines ; ne pas utiliser `advanceUntilIdle()` pendant qu'un ticker infini est collecté (le `runTest` ne finit jamais).
- **Tests intermittents sous charge** : `TripsFlowUiTest` (parcours de trajets, Robolectric/Compose), `TripsNavigationWiringTest`, `TripDetailWiringTest`, un test de `WidgetWiringTest` (course dans le test). Un test différent échoue à chaque fois ; ils passent seuls. Contournement : attentes plus longues, relance **du seul test**. Non résolu à la racine.
- **Maven Central en 429** : `repo1.maven.org` et `repo.maven.apache.org` répondent 429 durablement dans le bac à sable. Parade : miroir `https://maven-central.storage-download.googleapis.com/maven2/` via un fichier d'init Gradle réécrivant le dépôt (`-I /tmp/mirror.init.gradle`, à recréer à chaque session) ; `--offline` seul échoue au premier run. Les JAR Robolectric (`android-all-instrumented` 14 et 15, ~150 Mo) se posent à la main dans `~/.m2/repository/org/robolectric/android-all-instrumented/<version>/`. En local sur VS Code, cela ne se pose pas.
- **HyperOS et widgets** : le système tue les tâches en arrière-plan ; le bouton « Actualiser » passe par une activité relais, l'actualisation se déclenche au dessin d'un widget périmé, `updatePeriodMillis` 30 min (v0.15.2 à 0.15.4). Seul le téléphone de KarmaKat valide ces cas.
- **Direction « 1 sur 2 »** : le sens ne désignait pas le quai ; corrigé via le GTFS statique (v0.15.0).
- **MapLibre** : `NoClassDefFoundError` si le client HTTP est initialisé avant MapLibre (v0.14.2) ; APK de 94 Mo avec toutes les ABI → arm64 seule par défaut (`-PtbmAllAbis` pour les autres) ; MapLibre ne tourne pas sous Robolectric (fond aplat dans les tests).
- **Mocks d'API** : le garde-fou `NoRealNetworkGuardTest` interdit « mecatran.com » et `OkHttpClient` dans les tests (exception pour `DemoApiInterceptorTest`).

## 9. Reprendre dans VS Code

Prérequis : Git, **JDK 17**, SDK Android (plateforme 35, build-tools 35.0.0, cmdline-tools), VS Code avec les extensions Kotlin et Gradle (Android Studio reste le plus confortable pour l'émulateur et Compose ; voir `app/README.md`). Node et Python (Pillow) seulement pour les captures.

```
git clone https://github.com/lKarmaKat/TBMieux.git
cd TBMieux
git checkout dev
export ANDROID_HOME=$HOME/Android/Sdk     # ou sdk.dir=... dans app/local.properties (ignoré par git)
sdkmanager --licenses
sdkmanager "platforms;android-35" "build-tools;35.0.0" "platform-tools"
cd app
./gradlew assembleDebug testDebugUnitTest lintDebug
```

- L'APK debug : `app/app/build/outputs/apk/debug/app-debug.apk` (arm64 ; `-PtbmAllAbis` pour un émulateur x86_64). Installation et réglages HyperOS : `docs/installation.md`.
- Mode démo hors ligne (build debug) : Réglages → « Données de démonstration hors ligne » (voir `app/README.md`).
- Un seul test : `./gradlew testDebugUnitTest --tests '*NomDuTest*'`.
- Branche de travail : `git switch -c slice/sN-nom dev`. Commits atomiques en français. Pousser seulement `dev` (après fusion fast-forward), jamais `main`, jamais de force push.
- **Refaire le workflow avec Claude Code dans VS Code** : ouvrir le dossier, lancer Claude Code, lui donner ce document et la spec de la tranche ; lui demander d'utiliser des sous-agents Sonnet 5.5 (effort low pour l'implémentation, medium pour la relecture, high si la relecture porte sur un changement risqué) selon le §2, et de suivre le §3 à §7. Faire les vérifications du §7 soi-même ou les faire lancer et relire au coordinateur.
- Reste à faire (voir `06-plan-versions.md`) : la vérification sur appareil et les points restants listés par tranche (dont C5, localisation des bus, spec 12).
