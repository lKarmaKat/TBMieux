# 06 — Plan de réalisation par tranches (« slices »)

Chaque tranche est **verticale** : elle livre quelque chose d'utilisable de bout en bout, compile en CI et produit un APK installable. On n'attaque la tranche suivante que lorsque la précédente est validée.

## Tranches

### S0 — Socle
- Projet Gradle dans `app/`, écran Compose minimal, catalogue de versions.
- CI : compilation + tests + APK debug en artefact.
- **Accepté si** : un push déclenche la CI verte et l'APK s'installe et s'ouvre sur le téléphone.

### S1 — Données
- Client API (4 méthodes), DTO, modèles de domaine, Room, workers de mise à jour des référentiels.
- Tests de parsing sur les fichiers de `specs/exemples/`.
- **Accepté si** : au premier lancement, le cache contient ~200 lignes et ~5 200 arrêts ; les tests de parsing passent.

### S2 — Favoris (sans passages)
- E1 (liste vide/non vide), E2 par **recherche d'arrêt** → ligne → direction, stockage, suppression, réordonnancement.
- **Accepté si** : on crée un favori « Manège / ligne 1 / direction Artigues Blancherie », il survit au redémarrage, pas de doublon possible.

### S3 — Prochains passages dans l'application
- `stop-monitoring`, regroupement par arrêt, règles de temps, E1 avec passages, E3 détail, tirer pour rafraîchir, hors-ligne gracieux.
- **Accepté si** : les minutes affichées correspondent à celles de l'application TBM sur 3 favoris testés à quelques minutes d'intervalle ; coupure réseau = dernières données + âge.

### S4 — Perturbations
- `general-message`, filtrage par lignes des favoris, indicateur sur E1/E3, E4.
- **Accepté si** : un favori sur une ligne ayant une perturbation active affiche l'indicateur et le texte court/long.

### S5 — Premier widget (compact) + rafraîchissement
- Widget Glance 1 favori, écran de configuration à la pose, `RefreshWorker` périodique, bouton de rafraîchissement, nettoyage au retrait du widget.
- **Accepté si** : widget posé, bouton fonctionnel, rafraîchissement automatique observé, redémarrage du téléphone sans perte.

### S6 — Widgets moyen/grand + règles d'ancienneté
- Tailles réactives, plusieurs favoris par widget, bascule minutes → heures après 5 min, grisage après 15 min, indicateur de perturbation, bouton « Ajouter un widget » depuis l'application.
- **Accepté si** : mêmes favoris, deux widgets de tailles différentes cohabitent avec des listes différentes ; aucun compte à rebours périmé n'est affiché.

### S7 — Compléments (faite, v0.7.0)
- E2 par **ligne** (voie 2), réglages (E5), favoris obsolètes, états d'erreur finalisés.

### S8 — Durcissement (faite en grande partie, voir « Constats de S8 »)
- Accessibilité (TalkBack), contrastes, essais sur le matériel réel, nettoyage, documentation d'installation. Release signée uniquement si publication décidée.

### S9 découpée en S9a puis S9b (décision du 15/12/2026, session S9)
- **S9a (édition)** : modèle de données (tables `trip`, `trip_itinerary`, `trip_step`, plage d'activation), migration Room 5 → 6 testée (schéma exporté, additive), dépôt, règle « trajet actif » (horloge injectable), écran « Mes trajets » (E-liste) et écran de création/édition (nom, 1 à 3 itinéraires, étapes avec marge de marche, plage jours/heures, raccourcis Matin/Soir/Toute la journée), accès depuis E1. **Les favoris et les widgets existants ne changent pas** (la table `favorite` reste la source de E1 et des widgets).
- **S9b (résultat)** : `estimated-timetable`, calcul des itinéraires (départ, trajet, arrivée, correspondances avec marge), détail avec onglets et Précédent/Suivant, widget trajets, conversion des favoris en trajets, tests de câblage associés.

### S9 — Trajets (après S8)
Design validé par KarmaKat (maquette : onglet « Fusion » de https://claude.ai/artifact/UxiXq7oMaaLJwJvyiYfDXT ; les pistes 1 et 2 seules sont abandonnées).
- Un **trajet** (ex. « Aller travail », « Retour maison », nom modifiable) contient plusieurs **itinéraires**, chacun fait d'**étapes** (arrêt + ligne + sens).
- Le widget affiche, pour chaque itinéraire, les minutes d'attente et l'heure d'arrivée ; le plus avantageux (arrivée la plus tôt) est mis en avant.
- Chaque trajet a ses **jours** et son **début/fin de priorité**, réglés séparément ; hors plage, il descend en bas du widget en plus petit (option pour le cacher). Raccourcis **Matin / Soir** qui préremplissent une plage.
- Heure d'arrivée : `stop-monitoring` pour les minutes, puis `estimated-timetable` (ligne et sens obligatoires, ~120 Ko, chargé à la demande). La course se retrouve en ajoutant le suffixe `:LOC` à `DatedVehicleJourneyRef` (testé sur la ligne 1 à Manège).
- À vérifier : heures prévues avant l'horaire théorique de 16 min aux premiers arrêts.

### Carte (C1 à C5) : spec écrite (`09-carte-arrets.md`), à valider, après S9

### v2 — Carte
- Choix d'un arrêt sur une carte (fond de carte tiers, coordonnées déjà présentes dans `stoppoints-discovery`). Décisions à prendre à ce moment : fournisseur de tuiles, quotas, clé éventuelle (voir 07).

## Liste de contrôle manuelle des widgets (à chaque tranche S5–S8)

1. Poser un widget → l'écran de configuration s'ouvre ; annuler ne laisse pas de widget.
2. Choisir 2 favoris → ordre respecté.
3. Bouton de rafraîchissement → heure de mise à jour change.
4. Mode avion → dernières données + âge, aucun crash.
5. Redémarrage du téléphone → widget conservé.
6. Supprimer un favori utilisé par un widget → le widget se met à jour sans erreur.
7. Redimensionner → le contenu s'adapte.
8. Thème sombre / clair.

## Méthode de travail et modèles utilisés

Décision du propriétaire du projet (2026-12-15) : **un agent qui implémente, un agent qui relit**, avec les modèles suivants.

| Rôle | Modèle | Effort | Quand |
|---|---|---|---|
| Spécification, découpage d'une tranche en tâches, coordination | Sonnet 5.5 | (réglage de la session) | Début de chaque tranche |
| **Implémentation** d'une tâche | **Sonnet 5.5** | **medium** | Une tâche à la fois |
| **Revue** de l'implémentation | **Sonnet 5.5** | **high** | Après chaque tâche ou groupe de tâches |
| Escalade | Opus | — | **Uniquement en cas de problème** (voir ci-dessous) |

### Déroulement d'une tranche

1. **Découpage** : au début de la tranche, 5 à 10 tâches courtes (une case à cocher chacune) dans la description de la PR, avec pour chaque tâche : fichiers concernés, comportement attendu, critère de réussite.
2. **Implémentation** : un agent Sonnet 5.5 effort medium traite **une seule tâche**, avec pour tout contexte : la tâche, les fichiers de spécification qui la concernent (jamais tout le dossier) et le code touché. Il termine par un commit et la CI.
3. **Revue** : un agent Sonnet 5.5 effort high, **distinct de l'implémenteur**, relit uniquement le diff de la tâche par rapport aux specs et aux critères de réussite, et rend une liste de défauts classés (bloquant / à corriger / suggestion). Le contrôle automatique de la CI (compilation, tests, lint) passe **avant** la revue pour ne pas faire relire du code qui ne compile pas.
4. **Boucle** : corrections par l'implémenteur, nouvelle revue limitée aux corrections. Deux allers-retours maximum par tâche avant escalade.
5. **Clôture de tranche** : validation par le propriétaire du projet avec l'APK de la CI et, pour les widgets, la liste de contrôle manuelle ci-dessus.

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

## Constats de S5 (15/12/2026)

- `widgetFeatures="reconfigurable"` seul, sans `configuration_optional` (sinon Android 12+ saute l'écran de configuration à la pose).
- `WidgetRedrawWorker` pour les bascules à 5 et 15 min ; `nextTimeTransition` couvre Data, NoDeparture et l'heure du prochain passage affiché.
- `WidgetRedrawObserver` (debounce 400 ms) redessine le widget quand les favoris ou les passages changent.
- Récepteur `exported=false` ; `WidgetConfigActivity` exportée mais refuse un identifiant de widget inconnu.
- Configuration en choix unique (multi-sélection en S6) ; retour automatique à la configuration après « Ajouter un favori ».
- Bandeau Xiaomi dans E1 seulement ; E5 (S7) devra l'héberger et permettre de le révoquer. État « Données indisponibles » à faire en S7.
- Dette : les tests `MainActivity` utilisent le vrai conteneur et tentent des appels réseau vers l'API TBM (refusés) : à rendre hermétiques.

## Constats de S6 (15/12/2026)

- Widgets moyen et grand : liste de favoris à 2 passages (défilement), appui sur une ligne → E3, (Révisé en 0.19.x : plus d'en-tête, `SizeMode.Exact`, nombre de favoris visibles selon la hauteur repère retiré, compact aux tailles du moyen, passages 20/15/12 sp, taille de pose par défaut 3×3 ; limite de 6 favoris par widget.)
- Configuration multi-favoris (cases à cocher, ordre par boutons Monter/Descendre). Pas de migration Room : `widget_config` portait déjà la position.
- Bouton « Ajouter un widget » dans E3 (`requestPinAppWidget`) ; le favori d'origine est gardé 10 min en mémoire (perdu si le processus est tué). L'option dans E2 n'est pas faite.
- Tests hermétiques (client OkHttp local qui échoue, `HermeticApplication`).
- Correctif de pose : redessins différés (500 ms, 2 s) après la fin de la configuration, car le widget restait sur « Aucun favori » à la première validation. Cause supposée, à confirmer sur appareil.
- À faire en S7 : état « Données indisponibles », bandeau Xiaomi révocable (E5), favoris obsolètes, ajout par ligne.

## Constats de S7 (15/12/2026) — v0.7.0

- Favoris obsolètes : marquage dans la transaction `ReferentielDao.replaceAll` (arrêt ou ligne disparu, ou couple arrêt/ligne absent de `stop_point_line`), levé si ça revient ; référentiel vide ou mise à jour invalide ne marque rien ; aucune requête réseau pour un favori obsolète ; suppression proposée, jamais silencieuse. Pas de migration Room (colonne `obsolete` existante, version 5).
- E2 « Par ligne » : le référentiel ne donne ni le sens ni le rang des arrêts d'une ligne : liste **alphabétique des deux sens mélangés**, homonymes numérotés ; le sens est confirmé à la validation. Écart avec « arrêts dans ce sens ». Pas d'aperçu des passages avant validation (aussi absent de la voie par arrêt). 74 lignes sur 202 n'ont aucune destination connue : libellé « Sens 0/1 » (écart avec « jamais 0/1 seuls », à trancher).
- E5 : engrenage dans E1 ; MAJ du référentiel, section batterie Xiaomi avec révocation du masquage du bandeau, À propos (licence non nommée car encore à valider, cf. 07). Fréquence des widgets : information seulement.
- « Données indisponibles » : E1, E3, E4 et widgets (drapeau global d'échec complet de la dernière actualisation des widgets : imprécis, un favori sans cache peut l'afficher à tort ; un échec partiel n'est pas signalé). Dans E1, le message apparaît en en-tête et sur chaque ligne (redondant pour TalkBack, à revoir en S8).
- Une réponse de référentiel tronquée mais non vide serait acceptée : seuil de plausibilité à ajouter en S8.
- Tests : 659, 0 échec, 3 ignorés ; `NoRealNetworkGuardTest` garantit l'hermétisme. `WidgetWiringTest` « annulation pendant le lancement du bouton » intermittent (course dans le test). Le clic tactile réel sur le sélecteur « Par arrêt / Par ligne » n'est pas confirmé sous Robolectric : à vérifier sur appareil.
- Environnement : noms de tests avec accent ou « ; » font planter le compilateur Kotlin ; sous Robolectric (320 px) utiliser `assertExists`. Le premier lancement des tests télécharge les JAR Robolectric (Maven Central, 429 possibles).

## Décisions de KarmaKat du 15/12/2026 (à implémenter plus tard)

- **Couleurs** : garder les couleurs officielles des lignes TBM (bus et tram), adaptées aux thèmes clair et sombre (contraste) — S8.
- **Pas de notifications** de perturbation.
- **Rafraîchissement au déverrouillage** du téléphone : oui (à valider sur HyperOS).
- **Favoris par plage horaire** (matin/soir) : voir S9 « Trajets ».
- **Passage sans heure estimée** : affichage « icône + heure » : icône « pas de suivi » avec l'horaire théorique en petit (remplace le `~HH:mm` actuel) — S8, non fait en S7.
- Le nom reste TBMieux.

## Constats de S8 (15/12/2026)

- Faits : couleurs des lignes (table unique, **valeurs approximatives à vérifier par KarmaKat** dans `domain/LineColors.kt`), icône « pas de suivi » à la place de `~HH:mm`, actualisation au déverrouillage (récepteur dynamique, ne survit pas à la mort du processus par HyperOS : à valider sur appareil), « Aller / Retour » pour les directions inconnues, seuil de plausibilité du référentiel (50 %), « Données indisponibles » annoncé une fois, test WidgetWiringTest corrigé, passe TalkBack, guide `docs/installation.md`.
- À faire sur appareil : essais réels (TalkBack, HyperOS, déverrouillage), vérification des teintes et des icônes.
- Pas fait : release signée (non décidée).

## Revue de S8 (15/12/2026) — points restants

- Couleurs : teintes et catégories **approximatives**, à vérifier par KarmaKat ; la catégorie par nom de ligne n'est pas câblée (aucun appel ne passe `name`), seul le repli sur le code est actif (codes 17-29 et 60+ en couleur par défaut).
- Contraste : garanti seulement texte/fond de pastille ; grisage passé à 0,8 ; contraste fond de pastille/surface et textes des widgets non vérifiés.
- Seuil de plausibilité du référentiel : un rejet n'est pas mémorisé (nouveau téléchargement à chaque lancement, 5 tentatives du worker) ; message dédié dans E5 à faire.
- Favoris déjà créés : libellé « Sens 0/1 » conservé (pas de migration) ; « direction Retour » peut prêter à confusion avec le bouton Retour pour TalkBack.
- `UnlockReceiver` : meurt avec le processus (à valider sur HyperOS). Tests faibles : enregistrement du récepteur, rendu de l'icône « pas de suivi », cibles 48 dp du widget.
- Lint non exécuté (dépendances absentes hors ligne).
- Spec S9 : voir `specs/08-trajets-itineraires.md` (marge de marche réglable par étape, décidée le 15/12).

## Constats de S9a (15/12/2026) — v0.9.0

- Fait : modèle (`trip`, `trip_itinerary`, `trip_step`, plage), Room 6 (migration 5→6 additive, testée), dépôt, `isActive`, écrans « Mes trajets » et édition, accès depuis E1. 768 tests, 0 échec, 3 ignorés ; lint 0 erreur (61 avertissements de versions). Favoris et widgets inchangés.
- Écarts : cohérence « descente après montée » non vérifiable (pas de rang d'arrêt) ; plage passant minuit refusée ; « Toute la journée » = 00:00–24:00 ; un trajet sans plage (« toujours actif ») n'est pas éditable (à traiter en S9b avec la conversion des favoris) ; état d'édition perdu à la rotation, pas de confirmation en quittant (points restants dans `app/README.md`).
- Environnement : Maven Central répond 429 durablement ; miroir `https://maven-central.storage-download.googleapis.com/maven2/` utilisable (script d'init Gradle réécrivant l'URL de repo.maven.apache.org ; JAR Robolectric posés dans `~/.m2`).
- Leçon de revue : un callback ajouté à un `…Route` doit être transmis à l'écran ; `TripsNavigationWiringTest` passe par le vrai `TbmNavHost`.
- Reste : S9b (estimated-timetable, calcul, détail, widget, conversion des favoris).

## Constats de S9b (16/12/2026) — v0.10.0

- Fait : API `estimated-timetable` (cache mémoire 60 s, requête mutualisée, 3 requêtes au plus), `TripCalculator` (correspondances avec marge), détail du trajet (onglets 1/2/3, Précédent/Suivant, fin de service grisée, causes distinguées : arrêt non desservi, horaire incomplet), widget Glance des trajets séparé (ordre fixe, actif en grand, inactif atténué, plus rapide en vert, réveil aux bornes de plage), conversion applicative des favoris en trajets (idempotente, sans migration Room). 939 tests, 0 échec, 3 ignorés ; lint 0 erreur.
- Choix : `Status:false` normal pour estimated-timetable ; arrivée prévue aberrante (−5 / +90 min) remplacée par le départ prévu du même appel puis par le théorique ; détail ouvert par le bouton « Prochains départs » (la carte ouvre l'édition) ; résultats du widget en mémoire (« Non chargé » après mort du processus).
- À vérifier sur appareil : rendu du widget (hauteur, défilement, atténuation au soleil), thème sombre du détail, TalkBack des onglets, coût en données (~120 Ko par ligne et sens, aucun plafond horaire), cohérence des sens 0/1 hors ligne 1, seuil « ~10 courses » de l'horaire.
- Points restants : doublon rare de conversion si un trajet converti est modifié après un échec partiel ; `TripsFlowUiTest` intermittent sous charge ; cause réseau d'un échec d'horaire classée « serveur ». Détail dans `app/README.md`.
- Reste de la v2 : carte (C1 à C5, `specs/09-carte-arrets.md`).

## Constats de C1 (16/12/2026) — v0.11.0

- Fait : socle carte (MapLibre + OpenFreeMap, clair/sombre, repli sans fond), import GTFS statique (Room 7, `MIGRATION_6_7` testée, schéma exporté), écran carte, fiche d'arrêt à mi-hauteur avec sélecteur de sens et étoile favori, bouton « Choisir sur la carte » dans l'ajout de favori, entrée carte depuis E1. Aucune permission de position. Choix détaillés : `specs/09-carte-arrets.md` section 16 et `app/README.md`.
- Écarts : MapLibre épinglé à 13.0.2 (Kotlin 2.0.21) ; permissions MapLibre retirées du manifeste fusionné.
- Reste : C2 à C5 ; vérification sur appareil de la couche native de la carte.

## Constats de C2 (16/12/2026) — v0.12.0

- Fait : GTFS `stop_times` compact (Room 8, 6,2 Mo, import environ 22 s), fiche d'arrêt à trois crans, « Tous les horaires » (date, heures, passages, pastille temps réel), info trafic par ligne, lien Infos pratiques, détail d'une course, APK debug 93,8 Mo vers 51,0 Mo (arm64-v8a seul), version 0.12.0. Choix : `specs/09-carte-arrets.md` section 17.
- Écarts : « Ajouter à un trajet » omis (S9a sans entrée préremplie) ; heures en `HH:mm` ; dates limitées à 30 jours.
- Reste : C3 à C5 ; vérification sur appareil (crans, TalkBack, rendu natif).

## Constats de C3 (16/12/2026) — v0.13.0

- Fait : « Ma position » (permission au toucher), point bleu, arrêts proches de vous, « Effacer ma position », « + Trajet » et « Ajouter à un trajet » (nouveau trajet prérempli). 1 240 tests, lint 0 erreur. Choix : `specs/09-carte-arrets.md` section 18.
- Écarts : pas de centrage automatique sur la position ; descente non préremplie.
- Reste : C4 (carte des trajets : « Voir sur la carte », « Sur la carte » dans une étape), C5 ; vérification sur appareil. *(C4 fait, voir ci-dessous.)*

## Constats de C4 (16/12/2026) — v0.14.0

- Fait : carte d'un trajet (tracés GTFS par étape, pastilles, marche en pointillé, bulle, feuille avec onglets, prochains bus, ‹ ›), « Sur la carte » pour la montée et la descente d'une étape (descente après la montée), « Voir sur la carte » dans la fiche d'un favori. Choix : `specs/09-carte-arrets.md` section 19.
- Écarts : ordre montée/descente non revérifié à l'enregistrement ; « Voir sur la carte » d'une alerte reporté ; rendu natif non testé automatiquement.
- Reste : C5 ; vérification sur appareil.


## Revue de C4 (16/12/2026) — points restants

- Corrigés après relecture : montée au terminus (message « Aucun arrêt après celui-ci »), repli sur tout le réseau supprimé, « Réessayer » relit les tracés échoués. Suite finale : 1 326 tests, 0 échec (TripsFlowUiTest intermittent, passe seul), lint 0 erreur.
- Restants : projection d'un arrêt sans seuil de distance sur le tracé (saut possible pour une variante hors tracé) ; « prochains bus » des étapes suivantes issus des chaînes calculées ; « Voir sur la carte » depuis une alerte de perturbation à faire avec C5 ; ordre montée/descente non revérifié à l'enregistrement ; rendu natif de la carte à vérifier sur appareil.

## Correctifs après test sur le Redmi (16/12/2026) — v0.14.1

Retours de KarmaKat : fond de carte indisponible, horaires des itinéraires absents, widgets simples en panne, croix/poubelle non conformes à la maquette.

- **Horaires (cause : absents de la liste)** : le calcul sur données RÉELLES (stop-monitoring + estimated-timetable de la ligne 34 et du tram F, enregistrés le 16/12) donne bien des chaînes complètes ; les horaires n'existaient que dans le détail (flèche →), jamais sur « Mes trajets ». Désormais chaque carte affiche, par itinéraire, « Départ 10:25 (dans 25 min) · Arrivée 10:40 » (ou « Aucun départ », « Données indisponibles »…), calculé à l'ouverture de l'écran (au plus 1 fois / 30 s, jamais en boucle, un échec garde les anciens résultats). TalkBack lit aussi ces départs.
- **Maquette** : croix d'étape en rouge (`colorScheme.error`), « Supprimer » d'un itinéraire remplacé par une poubelle rouge (description TalkBack « Supprimer l'itinéraire N » conservée).
- **Carte (cause NON reproduite sans appareil)** : styles et tuiles OpenFreeMap répondent bien (vérifié depuis le bac à sable). Changements : le style est téléchargé par OkHttp puis donné à MapLibre en JSON, délai de 20 s au lieu d'une attente infinie, relevé de la dernière erreur réseau (style, tuiles, polices) ou du chargement natif, affiché sous « Fond de carte indisponible » (`MapDiagnostics`). **À relever sur le téléphone : le texte « Détail : … ».**
- **Widgets (cause NON reproduite sans appareil)** : le rendu RemoteViews réel n'a pas pu être testé sous Robolectric. Piste corrigée : l'écran de configuration refusait (et le lanceur retirait alors le widget) si le lanceur n'avait pas encore rattaché l'identifiant au récepteur ; il vérifie maintenant aussi `getAppWidgetInfo`. Si le problème persiste : relever le message exact du widget (« Impossible de charger », vide, absent de la liste).
- Test de câblage des nouveaux éléments : `TripsDepartureTest` (VM, texte, écran, route), `MapHttpTest`.

## Correctif v0.14.2 (16/12)
- Cause du « Fond de carte indisponible » (`NoClassDefFoundError: HttpRequestImpl`) : l'initialiseur statique de `HttpRequestImpl` lit le contexte d'application de MapLibre ; il était déclenché par `setOkHttpClient` AVANT `MapLibre.getInstance`. Ordre corrigé (`MapBootstrap`, test `MapBootstrapTest`). Les dépendances OkHttp/dex étaient correctes.

## Correctif v0.14.3 (16/12) — quai de montée automatique
- Cause : le référentiel liste un quai par sens sous le même nom, d'où « Manège (1 sur 2) » dans l'édition d'itinéraire.
- Choix : une fois ligne et sens choisis, les arrêts proposés sont ceux des séquences GTFS du sens (`stopSequences`) ; la descente ne propose que les arrêts après la montée. Changer de sens remplace le quai de montée/descente par celui de même nom desservi. Sans GTFS ou lecture vide : repli sur tous les arrêts de la ligne. Avant le choix du sens : un seul arrêt par nom.
- Seul cas restant de numérotation : un arrêt desservi plusieurs fois dans le même sens (boucle), libellé « Manège (passage 1 sur 2 de la ligne) ».
- Boucle : le libellé devient « Manège, vers <arrêt suivant> » (v0.15.0).

## Correctif v0.15.0 (16/12) — plus aucun « 1 sur 2 »
- Inventaire : ajout par arrêt (« Arrêt 1/2/3 »), ajout par ligne (« Arrêt 1 sur 2 portant ce nom »), sélecteur d'arrêt de l'édition d'itinéraire. Carte, fiche, widgets, favoris : pas de numérotation (la carte fait choisir un quai en le touchant, c'est voulu).
- Ajout par arrêt : nom à plusieurs quais → on choisit d'abord la ligne (union des lignes), puis le sens ; le GTFS désigne le quai (validation avec sens présélectionné). Un seul quai pour la ligne : choix sauté.
- Ajout par ligne : arrêts du sens seulement, dans l'ordre du parcours (GTFS).
- Reste ambigu (GTFS absent, ou deux quais dans le même sens) : quais proposés avec « vers <arrêt suivant> », à défaut les sens annoncés en temps réel à chaque quai.
- Limites connues : fusion des variantes de parcours par première apparition (l'ordre peut s'écarter sur les variantes) ; terminus sans indice.

## Correctif « màj » des widgets (16/12/2026) — v0.15.2
- Constat : « màj HH:mm » = heure du dernier **fetch réussi** de l'arrêt (`StopDepartures.fetchedAt`), pas l'heure de rendu ; elle est donc juste, mais ne bougeait plus quand aucune actualisation n'avait lieu. Causes : la tâche périodique WorkManager (15 min) est différée par HyperOS, et le récepteur de déverrouillage (enregistré dynamiquement) disparaît quand le processus est tué.
- Correctif : (1) tout dessin d'un widget avec des données de plus de 5 min, périmées, non chargées ou indisponibles demande une actualisation non forcée (`TbmieuxWidget.requestRefreshIfStale`, unique `KEEP`, plafond 15 s par arrêt) ; (2) `updatePeriodMillis` = 30 min sur le widget des favoris (réveil système sans WorkManager) ; (3) diagnostic dans Réglages : dernière actualisation des widgets (heure, bouton ou automatique, réussie ou échec).
- Limite connue : si HyperOS gèle l'appli et que le lanceur ne redessine pas le widget, seul le bouton d'actualisation ou l'ouverture de l'appli rattrapent.

## Correctif du bouton d'actualisation (16/12/2026) — v0.15.3
- Constat : le bouton passait par un travail WorkManager « expedited » (HyperOS peut le différer ; l'indicateur tournait jusqu'à 60 s sans rien faire), sans délai global (jusqu'à 40 s par appel réseau, messages après les passages, en série), et un échec n'était pas visible.
- Portée (réponse à « seulement l'arrêt du widget ou tous les favoris ? ») : **seuls les arrêts des favoris affichés par les widgets posés**, plus les messages de perturbation, plus les trajets actifs si le widget des trajets est posé. Pas les autres favoris.
- Correctif : (1) le clic exécute l'actualisation directement (`WidgetActions.requestRefresh` → `WidgetRefresher.refresh(force)`), plus de travail WorkManager pour le bouton ; (2) passages, messages et trajets en parallèle, chacun borné à 8 s (`FORCED_BUDGET`, 30 s en arrière-plan) : un dépassement = échec réseau, cache conservé ; (3) indicateur ramené de 60 à 20 s, toujours effacé à la fin (échec, délai, annulation) ; (4) échec du bouton visible 2 min dans la zone « màj » (« Échec, réessayez »), effacé par le prochain succès.

## v0.15.6 — couleurs officielles des lignes (16/12)
- Cause : la ligne F (tram) tombait dans `TramOther` (bordeaux 8C1D40, valeur posée de mémoire) dans la table de repli de `LineColors.kt`, seule utilisée par les widgets et les listes (le GTFS `route_color` n'est consulté que sur la carte). Les autres teintes étaient aussi fausses (A, B, C, D) et les catégories de bus (Corol, Citéis, Flexo) n'existent plus.
- Correction : table alignée sur `routes.txt` du GTFS (tram A 831F82, B E50040, C D35098, D 9262A3, E 967651, F F08700 ; Lianes 00B1EB, Principale 00A98B, Locale 76B82A, Directe 4A4A49, SCODI 164194, LE 006BB5, G/H 006685, nuit N1–N8 une couleur chacune) ; catégories de repli par code recalées sur le GTFS. Tests ajoutés dans `LineColorsTest`.

## v0.16.0 — S10 : choix de la ligne en grille de pastilles (16/12)
- Spec : `10-choix-ligne-grille.md` (implémentée, écarts listés en fin de fichier). Remplace la liste de numéros de l'étape de trajet par une feuille modale à 86 % : sections Tram / Bus / Bus de nuit / Autres, pastilles aux couleurs `route_color` du GTFS (repli : table de `LineColors.kt`), lignes sans couleur masquées, filtre « Lignes de l'arrêt » / « Toutes les lignes » avec avertissement sur le bouton, sélection par anneau et coche, bouton « Choisir la ligne X ».
- Après le choix, le champ « Ligne » montre la pastille, « Ligne 34 · Bus » et « Changer ».
- Tests : `LineGridTest` (classement, ordre, masquage, filtre), `StopCatalogRepositoryTest` (lignes d'une zone), `TripEditViewModelTest` (couleurs, lignes de l'arrêt, échecs), `TripLineGridUiTest` (clic pastille -> bouton -> `selectLine`, filtre, avertissement, fermeture ✕ et Retour, TalkBack), `MapPositionTripWiringTest` (vraie `MainActivity`, vraie base : ouverture depuis « Changer » avec arrêt préchoisi) ; `StepPickWiringTest` et `TripsFlowUiTest` adaptés à la grille.

## v0.17.0 — C6 : volet de la carte à trois crans (16/12)
- Demande de KarmaKat : le volet « arrêts proches » prenait la moitié de l'écran, sans pouvoir être baissé, et « Ma position » centrait sur un point caché par le volet. Décision : maquette `maquette-volet-carte.html`, variante A (volet classique) avec la pastille flottante de C au cran réduit. Choix : `specs/09-carte-arrets.md` section 20.
- Fait : volet à trois crans (réduit 88 dp à l'ouverture, mi-hauteur ≈ 45 %, plein écran), jamais fermé ; poignée glissable qui accroche au cran le plus proche ; pastille « 3 arrêts proches ▲ » (pluriel, zéro, inconnu) qui ouvre à mi-hauteur ; bouton ▲/▼ accessible (description et état TalkBack) ; Retour descend d'un cran ; « Ma position » flotte au-dessus du volet, centre le point bleu dans la zone non masquée (marge de caméra = hauteur du volet, barre de recherche en haut), recentre quand le volet change de cran et s'arrête au premier geste sur la carte.
- Tests : `NearbyPanelHeightsTest`, `MapNearbyPanelViewModelTest`, `MapNearbyPanelUiTest`, `PanelDragTest` (geste), `MapNearbyPanelWiringTest` (vraie `MainActivity`) ; `MapWiringTest`, `MapPositionTripWiringTest`, `MapPositionScreenUiTest` adaptés (la liste n'apparaît plus qu'après ▲).
- Écarts : pastille dans le volet de 88 dp (pas détachée des bords), pas de puces au cran réduit ; plein écran ≈ 80 % (recherche et bouton « Ma position » restent visibles) ; recentrage au cran atteint, pas pendant le glisser ; geste tactile non testable dans l'écran complet sous Robolectric (testé sur le panneau seul) ; rendu MapLibre natif (marge de caméra, geste) à vérifier sur appareil.
- Reste : vérification sur appareil (fluidité du glisser, TalkBack, marge de caméra réelle).

## v0.17.1 — bus en retard et icône « à l'approche » (17/12)
- Demande de KarmaKat : un bus à l'approche avec 30 min de retard n'apparaissait pas dans le widget (le suivant, à 17 min, prenait la place). Constat : tout le code de présentation (`DeparturePresenter`, purge, cache, tri) filtre déjà sur l'heure prévue ; **cause probable non vérifiée en conditions réelles** : stop-monitoring cesse de renvoyer une course dont la théorique est très échue (observé encore présent à 10 min de retard le 17/12, seuil au-delà inconnu), alors qu'`estimated-timetable` la garde.
- Correctif : `DelayedDepartureSource` (domaine) enveloppe la source de rafraîchissement et celle de la fiche d'arrêt ; après stop-monitoring, il lit `estimated-timetable` (cache mémoire 60 s) pour chaque ligne et les deux sens, et ajoute les courses absentes dont la théorique est échue et la prévue à venir (`delayedDepartures`). Un échec de ce complément n'en est jamais un pour l'actualisation. Les trajets (S9b) fusionnaient déjà les deux sources.
- Icône « à l'approche » : maquette (3 options), option B retenue (bus de profil + chevrons) ; `ic_approaching` / `ic_widget_approaching`, `DepartureTextFormatter.isApproaching`, `WidgetUiModel.primaryApproaching` / `WidgetRowModel.approaching`, `ApproachingTime` (Glance), `DepartureTimeView` et détail du favori.
- Tests : `DelayedDeparturesTest`, `DepartureTextFormatterTest`, `WidgetUiModelFactoryTest`.
- À vérifier sur appareil : un vrai bus en retard apparaît-il ? Si non, relever l'arrêt, la ligne et l'heure pour regarder la réponse brute.

## v0.18.0 — widget : retard et perturbation (17/12)
- Demande de KarmaKat : un bus en retard s'affichait « 20:34 » alors qu'il passait à 20:38. Constat : `DeparturePresenter` affiche déjà l'heure **prévue** (temps réel) quand elle existe ; si l'heure affichée reste la théorique, c'est que stop-monitoring renvoie lui-même prévue = théorique (non confirmé, à vérifier sur appareil : icône horloge rouge présente ou non).
- Ajout : icône « retard » (horloge rouge, `ic_widget_late`, `DepartureTextFormatter.isLate` = temps réel et écart ≥ 1 min) devant l'heure ou les minutes estimées, tous formats de widget. « À l'approche » garde la priorité.
- Perturbation : le triangle rouge est remplacé par un **point rouge** au coin de la pastille de ligne (`LineBadgeWidget(alertDot)`). L'icône « information » reste.
## Captures d'écran et comparaison aux maquettes (17/12/2026)

KarmaKat constate que les maquettes ne sont pas toujours respectées. Mise en place (détails et commandes : `specs/captures/README.md`) :

- **Captures** (Roborazzi) des tests Robolectric : écrans de la carte (arrêts proches, fiche mi-hauteur, fiche plein écran) et widgets compacts (étroit, large, alerte), en clair et sombre. Références versionnées dans `specs/captures/reference/` ; `verifyRoborazziDebug` échoue en cas de dérive. **Une modification volontaire de l'interface régénère les références dans le même commit** (`recordRoborazziDebug`), et le changement des PNG est relu comme du code.
- **Maquettes** HTML de `specs/` rendues en PNG (`scripts/captures/render-mockups.js`), et **comparaison côte à côte** (`scripts/captures/compare.py`) dans `specs/captures/comparaison/`.
- **Workflow de relecture** : pour chaque écran touché par une tranche, l'agent de relecture régénère les captures et la comparaison, joint (cite) l'image `comparaison/<écran>-<thème>.png`, nomme la maquette ou la spec de référence (`MAPPING` du script ; à compléter quand un nouvel écran est capturé) et liste chaque écart visible (textes, ordre, couleurs, espacements, éléments manquants). Un écran sans maquette est jugé sur la spec écrite, et on l'écrit dans la relecture. L'agent d'implémentation ajoute le test de capture de tout nouvel écran.
- **Non couvert** : widgets moyen et grand (liste), tuiles de carte et tracés, couleurs dynamiques du Redmi, TalkBack : à juger sur le téléphone.
- **Constats à la mise en place** : la maquette « fiche » de la carte (`fiche-*-1-fiche-mi-hauteur.png`) montre un en-tête de ligne centré (pastille « 34 », « Favori » / « + Trajet »), un bandeau « Arrêt accessible » et une carte avec tracé ; l'écran réel capturé à mi-hauteur a un volet plus bas, une liste de sens avec étoiles et « Tous les horaires » en lien. La comparaison est dans `specs/captures/comparaison/carte-2-fiche-mi-hauteur-*.png` : à trancher avec KarmaKat (maquette ou écran réel à mettre à jour). Widget compact étroit (110 dp) : le nom de l'arrêt est tronqué (« M… ») et les minutes réduites à « … » dans la capture : à confirmer sur le Redmi.

### Mise en conformité de la fiche d'arrêt avec la maquette (17/12/2026)

Demande de KarmaKat : l'existant doit correspondre aux maquettes. Fiche mi-hauteur alignée sur `parcours-*-3-fiche-sens` : titre plus grand et sous-titre « Choisissez le sens à suivre », lignes de sens avec grande pastille, « → sens » en gras, passages séparés par « · », sens sélectionné en carte arrondie, pastilles « + Trajet » (ton plein, arrondie) et « ♿ Arrêt accessible » sous la liste (l'accessibilité n'est plus un sous-titre). Plein écran (`fiche-*-2`) : nom de l'arrêt plus grand, en-tête resserré. Références de capture régénérées.

**Écarts restants** (voir `specs/captures/comparaison/carte-2-*` et `carte-3-*`) : boutons Actualiser et Fermer dans le titre du volet (absents de la maquette, nécessaires : la maquette ferme par la flèche ← sur la carte) ; volet pleine largeur, pas en carte flottante aux coins arrondis avec marge ; « Réduire la liste des sens » et « Tous les horaires » restent des boutons texte (absents de la maquette 3) ; la maquette `fiche-1` (en-tête centré, un seul sens sélectionné) n'a pas d'équivalent : c'est l'état « un sens choisi » de la même fiche, à traiter si KarmaKat veut ce rendu ; carte (tracé, bulle, flèche ←, bandeau « Arrêt accessible » sur la carte) non capturée ; libellé « + Trajet » (maquette 3 : « + Ajouter à un trajet »).

**Fiche à un sens (17/12/2026, demande « Applique »)** : quand un seul sens est affiché (`expanded = false`), l'en-tête est centré comme `fiche-*-1-fiche-mi-hauteur` : grande pastille, arrêt, « → sens ▾ (2 sens, 1 autre ligne) » (le ▾ rouvre la liste de tous les sens), pastilles « ☆/★ Favori » et « + Trajet », carte des prochains passages, pastille « Arrêt accessible », « Tous les horaires ». Capture `carte-4-fiche-un-sens`. Écarts : Actualiser et Fermer en haut à droite ; la carte des passages n'affiche pas « Dernier passage 23:12 · prochain 05:48 » ni l'icône horloge (donnée non disponible) ; « Tous les horaires » n'est pas inclus dans la fiche mi-hauteur (cran plein écran) ; bandeau « Arrêt accessible » sur la carte non fait (pastille dans la fiche).


## Mode démo hors ligne (v0.18.1, 17/12)

Demande de KarmaKat : pouvoir builder et voir le rendu sans appeler l'API TBM. Livré (build debug uniquement) : `DemoApiInterceptor` sert les réponses de `specs/exemples` (horodatages décalés sur « maintenant », arrêt demandé substitué à l'arrêt 279 de l'exemple), le GTFS statique est refusé (repli sur l'extrait embarqué), arrêts de démo dans `app/src/debug/assets/demo/` (Manège, Blancherie, ligne 1). Interrupteur dans Réglages (section visible seulement en debug) ; il relance la mise à jour des référentiels. Le release ne contient ni les exemples ni l'interrupteur. Guide Android Studio dans `app/README.md`. Limite : les tuiles de carte ne sont pas simulées.
