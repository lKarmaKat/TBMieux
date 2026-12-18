# 09 — Carte des arrêts, fiche d'arrêt et carte des trajets

Statut : **spec rédigée le 2026-12-15 à partir des demandes et validations de KarmaKat** (maquettes dans `carte/`, clair et sombre). Elle est à réaliser **après** S9 (Trajets, voir 08) ou avant, selon la réponse à la question Q5 (section 14). Elle complète 08 et ne le remplace pas.

Les heures, lignes, tracés et noms de rues des maquettes sont des **exemples inventés**, posés sur un vrai fond OpenStreetMap de Mérignac. Le fond sombre des maquettes est simulé ; le vrai rendu dépendra du style sombre choisi (section 6).

## 1. Objectif et périmètre

KarmaKat veut « ça » (appli TBM officielle, `carte/tbm-officielle-*`) dans TBMieux : une **carte** où l'on touche un arrêt, une **fiche d'arrêt déroulante** avec les passages et les horaires, et, pour un trajet à plusieurs bus, une **carte du trajet** où l'on voit quel bus arrive quand.

Décisions de KarmaKat (2026-12-15) :
- « **Je veux tout** » : choix d'un arrêt sur la carte, tracé des lignes, position de l'utilisateur, carte d'un trajet avec les bus de chaque étape.
- Carte **MapLibre, sans compte Google**.
- Thèmes **clair et sombre** : les maquettes `parcours-*`, `fiche-*` et `maquette-*-2-trajet` sont validées (« j'aime beaucoup »).
- **Localisation des bus : plus tard** (section 11), pas dans cette spec.

| Dans cette spec | Plus tard | Hors périmètre |
|---|---|---|
| Carte, fiche déroulante, horaires du jour, détail d'une course, carte d'un trajet, position de l'utilisateur, info trafic | Position des bus en temps réel | Billets, calcul d'itinéraire par l'appli (08 : l'utilisateur compose ses trajets) |

## 2. Vocabulaire

- **Couple ligne + sens** : une ligne dans un sens avec son terminus (« 34 → Talence Peixotto »). Un **favori** reste un couple + un arrêt (inchangé).
- **Fiche d'arrêt** : la feuille qui s'ouvre quand on touche un arrêt.
- **Course** : un passage programmé d'un bus sur toute la ligne (08 §4).
- **Cran** : une des trois hauteurs de la fiche (bas, moyen, haut).

## 3. Parcours et écrans

Le parcours actuel de KarmaKat : chercher l'arrêt par son nom, le sélectionner, voir les terminus de chaque sens, choisir le bon, mettre en favori. La carte **ajoute un mode** (la recherche et « par ligne » restent) et **supprime l'étape « voir les terminus »**.

### 3.1 Ajouter un favori (existant, modifié)

La recherche par nom est conservée. Nouveau bouton **« Choisir sur la carte »** à côté de « Par ligne ». (L'écran 1 des maquettes est ma reconstitution de l'écran actuel : à corriger s'il diffère.)

| Clair | Sombre |
|---|---|
| ![](carte/parcours-light-1-ajout-favori.png) | ![](carte/parcours-dark-1-ajout-favori.png) |

### 3.2 Carte d'exploration

Carte plein écran, centrée sur la position si autorisée (section 7), sinon sur le dernier arrêt vu, sinon sur Mérignac. Barre de recherche en haut (même moteur que S2). Les arrêts apparaissent en **pastilles** à partir d'un zoom suffisant (message « Zoomez pour voir plus d'arrêts » en dessous), regroupés en amas quand ils sont trop denses. Le point bleu marque la position. Le **volet du bas** liste les **arrêts proches** avec leurs lignes ; il a **trois crans** et ne disparaît jamais (voir §20). Toucher un arrêt (carte ou liste) ouvre sa fiche (3.3).

| Clair | Sombre |
|---|---|
| ![](carte/parcours-light-2-carte.png) | ![](carte/parcours-dark-2-carte.png) |

### 3.3 Fiche d'arrêt déroulante

Modèle : l'appli TBM (`carte/tbm-officielle-ligne34-clair.jpg`, `tbm-officielle-fiche-1-carte-et-horaires.jpg`, `tbm-officielle-fiche-2-horaires-trafic.jpg`). Trois crans.

**Cran moyen** (ouverture) : carte visible avec le tracé du couple sélectionné et la bulle du nom de l'arrêt ; badge de ligne, nom, sens avec sélecteur ▾ ; boutons **Favori** (étoile) et **+ Trajet** ; « Arrêt accessible » si la donnée existe ; **prochains passages** avec « Temps réel » ou « Horaire théorique », ou « Pas de passage prochainement » (avec dernier et prochain passage) ; début de « Tous les horaires ».

**Choix du sens** : le sélecteur (ou, à l'ouverture depuis la carte, la liste) donne **directement tous les couples ligne + sens de l'arrêt**, chacun avec ses prochains passages et une **étoile** : une étoile = un favori. Le couple sélectionné dessine son tracé.

| Clair | Sombre |
|---|---|
| ![](carte/parcours-light-3-fiche-sens.png) | ![](carte/parcours-dark-3-fiche-sens.png) |
| ![](carte/fiche-light-1-fiche-mi-hauteur.png) | ![](carte/fiche-dark-1-fiche-mi-hauteur.png) |

**Cran haut (plein écran)** : la fiche se réduit en **en-tête compact** (retour, badge, nom tronqué, sens ▾, étoile) ; défilent :
1. **Tous les horaires** (« à titre indicatif ») : sélecteur de date ‹ Mer. 16 décembre ▾ ›, pastilles d'heures, liste des passages de l'heure (terminus + heure, chevron ›), pastille « Mis à jour : N s » pour le temps réel ;
2. **Info trafic** : les perturbations de S4 filtrées sur la ligne et l'arrêt ;
3. **Infos pratiques** (affluence, plans PDF, fiches horaires) : voir question Q3.

Un bouton « Carte » redescend au cran moyen.

| Clair | Sombre |
|---|---|
| ![](carte/fiche-light-2-fiche-plein-ecran.png) | ![](carte/fiche-dark-2-fiche-plein-ecran.png) |

**Cran bas** : simple bandeau (badge, arrêt, étoile) pour mieux voir la carte.

### 3.4 Détail d'une course (hypothèse H1)

Toucher une heure dans la liste ouvre le **détail de cette course** : liste des arrêts avec leurs heures, arrêt de montée marqué, tracé de la course sur la carte, bouton « Ajouter à un trajet ». Heures théoriques tant qu'aucun temps réel n'existe pour la course. C'est aussi l'écran ouvert depuis une étape de trajet (3.5).

| Clair | Sombre |
|---|---|
| ![](carte/fiche-light-3-detail-course.png) | ![](carte/fiche-dark-3-detail-course.png) |

### 3.5 Carte d'un trajet (maquette validée)

Depuis le détail d'un trajet (08 §3.3), un bouton **« Voir sur la carte »** ouvre la carte de l'**itinéraire choisi** (onglet 1/2/3) : tracé de chaque étape dans la couleur de sa ligne, pastilles de montée et de descente, marche entre deux étapes en pointillé, bulle « Monter ici · 34 ». La feuille du bas reprend le détail de 08 : onglets d'itinéraires avec heure d'arrivée (★ sur le plus rapide), étapes avec **les prochains bus de chaque étape et leurs heures** (le bus utilisé par l'itinéraire est repéré), correspondance avec marge, ‹ Précédent / Suivant ›.

Comportements :
- toucher une **étape** (carte ou liste) la met en avant et affiche les prochains bus de sa ligne à l'arrêt de montée (« dans N min », temps réel ou théorique, règles de S3) ;
- toucher un **onglet** d'itinéraire redessine la carte sur celui-ci, les autres sont masqués ;
- ‹ Précédent / Suivant › met à jour les heures sur la carte ;
- on voit des **heures de passage**, pas la position vivante des bus (section 11).

| Clair | Sombre |
|---|---|
| ![](carte/maquette-light-2-trajet.png) | ![](carte/maquette-dark-2-trajet.png) |
| ![](carte/maquette-light-1-arret.png) | ![](carte/maquette-dark-1-arret.png) |

### 3.6 Choisir un arrêt sur la carte dans une étape de trajet

Dans le formulaire d'étape (08 §3.2), « Monter à » et « Descendre à » ont chacun deux boutons : **« Sur la carte »** et **« Rechercher »**. Sur la carte, le tracé de la ligne est affiché et **seuls les arrêts situés après la montée, dans le sens choisi, sont proposés** pour la descente.

| Clair | Sombre |
|---|---|
| ![](carte/parcours-light-4-etape-trajet.png) | ![](carte/parcours-dark-4-etape-trajet.png) |

### 3.7 Points d'entrée vers la carte

Bouton « Choisir sur la carte » (3.1) ; « Voir sur la carte » dans la fiche d'un favori, dans le détail d'un trajet (3.5) et dans une alerte de perturbation (pour situer l'arrêt). Le widget n'ouvre pas la carte : il ouvre le détail du trajet, comme dans 08.

## 4. Règles d'affichage

- **Passages** : règles de S3 (minutes arrondies vers le bas, « Proche » sous 1 min, HH:mm à partir de 60 min, `~HH:mm` pour un horaire théorique seul).
- **Horaires du jour** : toujours théoriques (GTFS) ; la liste d'une heure peut mêler passages temps réel (en gras avec minutes) et théoriques.
- **Favoris** : l'étoile lit la base ; un couple déjà favori est plein ; retirer un favori demande confirmation. Les homonymes restent regroupés comme en S2 ; la carte montre le quai réel au zoom fort.
- **Arrêts sur la carte** : aucun sous un seuil de zoom, puis pastilles, amas si dense ; l'arrêt sélectionné est plein, les autres cerclés.
- **Tracés** : couleur officielle de la ligne (variante sombre contrastée) ; trajet : une couleur par étape, marche en pointillé gris.
- **Mention OSM** « © OpenStreetMap contributors » toujours visible sur la carte.

## 5. Données

| Besoin | Source | État |
|---|---|---|
| Coordonnées des arrêts | `stoppoints-discovery` (S1) | **À vérifier** dans les exemples ; sinon `stops.txt` du GTFS |
| Prochains passages | `stop-monitoring` (S3) | Existant |
| Course d'un trajet, arrivée aux arrêts | `estimated-timetable` (08 §4) | Vérifié sur la ligne 1 |
| **Tracé des lignes** | GTFS statique, `shapes.txt` | **À vérifier** (lien, licence, forme) ; absent de SIRI-Lite |
| Couleurs officielles des lignes | GTFS `routes.txt` | À vérifier |
| **Horaires du jour, détail d'une course** | GTFS `stop_times.txt`, `calendar.txt`, `calendar_dates.txt` | À vérifier |
| Accessibilité des arrêts | GTFS `stops.txt` (`wheelchair_boarding`) | À vérifier |
| Info trafic | `general-message` (S4) | Existant |

**GTFS statique** : à télécharger rarement (au plus une fois par jour, contrôle de version ou d'en-tête), validé avant remplacement, **une réponse invalide ne vide jamais le cache**. Stocké dans Room (tables indexées par arrêt et par course, polylignes simplifiées), **migrations versionnées avec schéma exporté et test**, jamais destructives. Poids et durée d'import à mesurer avant de fixer la forme. Les lignes dont les données manquent (74 lignes sans destinations, 1 313 arrêts sans `StopAreaRef`, voir contexte) doivent être gérées sans planter.

Contraintes reprises du projet : ne jamais marteler l'API ; une requête `estimated-timetable` par ligne + sens, mutualisée et en cache court ; horloge injectable, fuseau Europe/Paris, `CancellationException` jamais avalée, rien de bloquant sur le thread principal.

## 6. Carte : MapLibre et fond de carte (décidé)

MapLibre (BSD) est le moteur d'affichage ; il lui faut un style et des tuiles. Données OpenStreetMap (ODbL) : mention obligatoire.

| Source de tuiles | Clé | Coût | Remarques |
|---|---|---|---|
| **OpenFreeMap** (vecteur, `tiles.openfreemap.org`) | non | gratuit, sans quota annoncé | service communautaire sans garantie ; style sombre à vérifier ou à fabriquer ; **proposée pour démarrer** |
| MapTiler / Stadia / Protomaps hébergé | oui | palier gratuit limité | clé à ne jamais committer ; conditions à relire avant Play Store |
| Serveur OSM public (raster) | non | gratuit | politique d'usage : non prévu pour une appli diffusée ; OK pour une maquette ; à éviter en publication |
| CARTO | **oui** | — | testé le 15/12 : « API KEY REQUIRED » ; écarté |
| Auto-hébergé (PMTiles) | non | fichier quelques dizaines de Mo | le plus durable, le plus lourd |

Hors ligne : MapLibre met en cache les tuiles vues ; un fichier PMTiles Bordeaux permettrait une carte sans réseau (non nécessaire en v1, les passages exigent le réseau). Cache actif, pas de préchargement massif, User-Agent propre à l'appli. Les domaines des fournisseurs doivent être autorisés dans le réseau des agents de développement (déjà fait le 15/12 pour `tile.openstreetmap.org`, `tiles.openfreemap.org`, `basemaps.cartocdn.com`).

## 7. Position et permissions

Depuis C3 (v0.13.0) : `INTERNET` plus `ACCESS_COARSE_LOCATION` et `ACCESS_FINE_LOCATION`, aucune collecte. Le point bleu demande `ACCESS_COARSE_LOCATION` ou `ACCESS_FINE_LOCATION`, **demandée à l'exécution au moment où l'utilisateur touche « Ma position »**, jamais au lancement ; position traitée sur l'appareil, jamais envoyée, jamais stockée, pas en arrière-plan. Un refus laisse la carte utilisable (démarrage sur Mérignac). Manifeste et spec de confidentialité à mettre à jour. **À confirmer par KarmaKat (Q1).**

## 8. Thèmes (clair et sombre)

Jetons de 08 §5 pour fiche, bulle et boutons (fond #EEF1F6/#0C1118, surface #FFFFFF/#18212C, accent #0B5CAD/#7DB4EE, arrivée la plus tôt #1B7A3D/#6FD08C). **Style de carte sombre obligatoire** (une carte claire sous une fiche sombre éblouit). Les tracés prennent la variante sombre de la couleur officielle de la ligne ; vérifier le contraste du vert de la 34 sur fond sombre et sur le Redmi Note 13 en plein soleil.

## 9. Accessibilité et textes

- Textes dans `strings.xml`.
- Une carte est peu utilisable avec TalkBack : toujours une **alternative complète** (recherche, « par ligne », liste « Arrêts proches »). Les crans de la fiche sont aussi atteignables par boutons « Agrandir / Réduire la fiche ».
- Fiche, étoile, pastilles d'heures, ‹ › : `clearAndSetSemantics`, libellé et état (étoile pleine/vide, heure sélectionnée), zones ≥ 48 dp.

## 10. Tests de câblage (obligatoires)

« Choisir sur la carte » → carte ; toucher un arrêt → fiche du bon arrêt ; sélecteur de sens → tracé et passages du bon couple ; étoile → favori créé et visible dans la liste (et retiré à confirmation) ; tirer ou toucher → cran changé ; pastille d'heure → liste de l'heure ; ‹ › date → jour suivant/précédent ; heure → détail de course ; « Voir sur la carte » (trajet) → carte de l'itinéraire ; onglet → itinéraire affiché ; étape → bus de la ligne ; « Sur la carte » dans une étape → arrêt renvoyé au formulaire, seulement des arrêts postérieurs ; retour → carte conservée à la même position ; refus de permission → appli utilisable.

## 11. Plus tard : localisation des bus

Demandée par KarmaKat « pour plus tard » : afficher sur la carte la position vivante des bus d'une ligne ou d'un trajet. **Hors de cette spec, mais à ne pas empêcher.** Pistes à vérifier (rien n'a été testé) : la méthode SIRI `vehicle-monitoring` du même fournisseur (non listée dans les méthodes utilisées), ou un flux GTFS-Realtime (`VehiclePositions`). Questions : disponibilité et licence, fréquence de mise à jour, coût en données et en batterie, lien entre un véhicule et une course (`DatedVehicleJourneyRef`), animation des marqueurs. Cela modifie le principe « pas de position des bus » du périmètre initial : à reformaliser dans une spec dédiée.

## 12. Découpage proposé (à valider, après S9)

Ce découpage est une **proposition** ; les tranches suivent le workflow habituel.
- **C1 Socle carte** : MapLibre, import GTFS (arrêts, tracés, couleurs), carte d'exploration, fiche cran moyen, choix du sens, favori depuis la carte.
- **C2 Fiche complète** : cran haut, tous les horaires, info trafic, détail de course.
- **C3 Position** : permission à la demande, point bleu, arrêts proches.
- **C4 Carte des trajets** : « Voir sur la carte », « Sur la carte » dans une étape.
- **C5 (plus tard)** : localisation des bus.

## 13. Coûts

- Cartes : gratuites avec OpenFreeMap/OSM en usage personnel ; payant éventuel avec un fournisseur à clé ; conditions à relire avant Play Store.
- GTFS : gratuit (open data) ; poids, durée d'import et fréquence à mesurer.
- Batterie et données : tuiles + horaires + temps réel, à mesurer.
- Développement : plusieurs tranches (section 12), plus lourdes que S9.

## 14. Questions ouvertes

- **Q1.** Position : localisation demandée à l'exécution (section 7) ou aucune permission de plus ?
- **Q2.** OK pour le GTFS statique TBM (tracés, couleurs, horaires) ? Licence et lien à vérifier.
- **Q3.** « Infos pratiques » (affluence, plans PDF, fiches horaires) : dans TBMieux, ou simple lien vers le site TBM, ou hors périmètre ?
- **Q4.** Détail d'une course (3.4) : voulu ? « Tous les horaires » en heures théoriques « à titre indicatif » : OK ?
- **Q5.** Ordre : cette spec avant ou après S9 (Trajets) ?
- **Q6.** L'étiquette « Arrêt accessible » est-elle utile ?
- **Q7.** L'écran « Ajouter un favori » actuel ressemble-t-il à ma reconstitution (3.1) ?
- **Doutes techniques** : coordonnées d'arrêts dans `stoppoints-discovery` ; forme et poids du GTFS ; style sombre OpenFreeMap ; geste de la fiche en trois crans et conflit avec le défilement (à tester sur appareil) ; limites de débit de l'API ; hors ligne.

## 15. Index des captures

`carte/` : `tbm-officielle-*` (3 captures de l'appli TBM, clair) ; `parcours-{light,dark}-1…4` (favori, carte, fiche et sens, étape de trajet) ; `fiche-{light,dark}-1…3` (mi-hauteur, plein écran, détail de course) ; `maquette-{light,dark}-1-arret` et `-2-trajet` (arrêt choisi, carte d'un trajet). Source de la spec précédente (brouillon) non conservée dans le dossier.

## 16. Choix retenus pour C1 (16/12/2026, v0.11.0)

Réponses prises sans question, selon l'option recommandée en section 14.

- **Q1 Position** : aucune permission, aucun point bleu. Le manifeste retire explicitement les permissions de position et Wi-Fi que MapLibre ajoute (`tools:node="remove"`) ; seule INTERNET reste (`ManifestTest`). Carte centrée sur le dernier arrêt consulté (DataStore), sinon Mérignac.
- **Q2 GTFS** : import de `stops`, `routes`, `shapes`, `trips` seulement ; `stop_times` n'est jamais lu (l'archive est lue en flux, l'analyse s'arrête après ces quatre fichiers). Mesuré sur l'archive réelle : 778 ms, 202 lignes, 5 239 quais (= référentiel S1), 2 185 zones, 245 couples tracés, 16 458 points après Douglas-Peucker 10 m, 64 Ko de blobs.
- **Q3 Infos pratiques** : hors C1.
- **Q4 Détail d'une course / horaires** : hors C1 (C2).
- **Q5 Ordre** : après S9, tranche C1 livrée.
- **Q6 Accessible** : étiquette « accessible » ajoutée au titre de la fiche (wheelchair_boarding du GTFS), lue par TalkBack.
- **Q7 Écran d'ajout** : bouton « Choisir sur la carte » à côté de « Par ligne ».
- **Style sombre** : OpenFreeMap fournit `styles/dark` (HTTP 200 vérifié) ; pas de style dérivé. Style clair : `liberty`. Repli : fond uni et message si le style est injoignable. Attribution « © OpenStreetMap contributors » toujours visible.
- **MapLibre 13.0.2** (et non 13.8.0) : les versions récentes sont compilées avec Kotlin 2.2, incompatible avec Kotlin 2.0.21 du projet.
- **Clé de rapprochement avec S1** : `route_id` « 01 » ↔ `bordeaux:Line:01:LOC` ; `stop_id` de quai « 4970 » ↔ `bordeaux:StopPoint:BP:4970:LOC` ; zone (`location_type=1`, parent des quais) ↔ `StopAreaRef`. direction_id 0/1 ↔ DirectionRef « 0 »/« 1 » (cohérence vérifiée surtout pour la ligne 1).
- **Couples ligne+sens de la fiche** : après un stop-monitoring réussi, un couple n'est masqué que si la ligne a des départs observés dans l'autre sens mais aucun dans celui-ci ; sans départ observé, les deux sens restent. Libellé : sens observé, puis découverte des lignes, puis headsign GTFS, puis Aller/Retour.
- **Import** : au plus un téléchargement par jour (ETag / Last-Modified), WorkManager (réseau + batterie non faible), validation avant remplacement, remplacement transactionnel, réponse invalide jamais destructive, contrôle de plausibilité (≥ 50 %) si la source actuelle est le réseau, jeu d'exemple embarqué (`specs/exemples/gtfs/`) en repli.
- **Non testé automatiquement** : la partie native MapLibre (couches, correspondance toucher → arrêt) ; isolée derrière `MapSurface`, simulée par `FakeMapSurface`. À vérifier sur appareil.

## 17. Choix retenus pour C2 (16/12/2026, v0.12.0)

Réponses prises sans question, selon l'option recommandée en section 14.

- **Q2 GTFS (suite)** : `stop_times` est désormais lu, sous forme **compacte** : 505 séquences d'arrêts (patterns) dédupliquées, 12 284 profils de temps (décalages en secondes depuis le départ du premier arrêt, encodés en varint de deltas) et 68 377 courses (pattern, profil, service, départ). L'heure d'un passage est `départ de la course + décalage de l'arrêt`. Les heures de service dépassent 24:00 : le jour D montre les courses du service de D avant 24:00 et celles du service de D-1 au-delà de 24:00 (voir « Changement d'heure » plus bas). Les heures manquantes (créneaux non renseignés) sont interpolées. Une course sans service connu est ignorée ; un arrêt inconnu de `stops.txt` est toléré.
- **Mesures (archive réelle, un seul téléchargement, `RealGtfsImportTest`)** : analyse 4,1 s, import complet environ 22 s sous Robolectric (cibles : moins de 60 s), base de 6,2 Mo (cible : moins de 40 Mo), 68 passages d'une ligne et d'un sens pour un jour lus en 35 ms.
- **Base** : Room 8, migration 7 vers 8 additive (6 tables `gtfs_service`, `gtfs_service_date`, `gtfs_pattern`, `gtfs_pattern_stop`, `gtfs_time_profile`, `gtfs_trip`), schéma `8.json` exporté, `MigrationTest` (favoris conservés). Une base de C1 sans horaires est traitée comme « à rafraîchir » au démarrage, sans requête conditionnelle (un 304 laisserait les horaires absents) et **au plus une tentative réseau toutes les 6 heures** (pas de boucle de téléchargements) ; une réponse GTFS invalide ou sans horaires ne vide jamais le cache. Le contrôle de plausibilité reste à 50 % pour les lignes, arrêts et tracés ; pour les **courses** (variation saisonnière) l'archive n'est refusée que sous 20 % du stock ou sans aucune course. Les courses écartées à l'import sont comptées (`skippedTrips`) et journalisées, jamais bloquantes. `GtfsWorker` ne réessaie pas une archive invalide (`Result.failure`) ; il réessaie les erreurs réseau et SQLite.
- **Crans** : cran bas (bandeau : badge, arrêt, étoile), cran moyen (C1), plein écran. Tirer la poignée ou le bandeau (seuil de 24 dp) ou la toucher change de cran ; actions personnalisées TalkBack « Agrandir / Réduire la fiche ». Le bouton « Carte » du plein écran, la flèche de retour et le retour système redescendent au cran moyen ; depuis le détail d'une course, le retour système revient d'abord au plein écran.
- **Tous les horaires** : horaires théoriques du GTFS (jamais présentés comme du temps réel). Sélecteur de date `‹ jour ▾ ›` limité à aujourd'hui jusqu'à 30 jours après (menu déroulant), pastilles d'heures (heure courante présélectionnée), liste des passages de l'heure (terminus et heure). Quand l'heure affichée mêle du temps réel (règles de S3 : gras avec minutes), la pastille « Mis à jour : N s » apparaît ; le temps réel est rapproché du théorique à 3 minutes près, un à un.
- **Info trafic** : messages du cache S4 (`alert_cache`, `AlertRules.displayable`) filtrés sur la ligne du couple affiché, perturbations d'abord ; message distinct si le cache n'a jamais été chargé.
- **Q3 Infos pratiques** : simple lien vers `https://www.infotbm.com` (intent `ACTION_VIEW`, message de repli si aucun navigateur).
- **Q4 Détail d'une course** : liste des arrêts avec heures, arrêt de montée marqué, tracé du couple (ligne brisée des arrêts en repli). Retour au plein écran avec le jour et l'heure conservés.
- **APK** : `abiFilters` limités à arm64-v8a (MapLibre embarque 15 Mo de natif par ABI ; minSdk 31). `-PtbmAllAbis` rétablit armeabi-v7a, x86_64 et x86. APK debug 93,8 Mo puis 51,0 Mo ; release (R8 déjà actif) 21,4 Mo ; le build release passe, sans règle R8 supplémentaire (MapLibre fournit les siennes).

- **Horaires absents ou partiels** : « horaires pas encore disponibles » (base sans horaires), « extrait seulement » (les 62 courses embarquées : aucun passage n'y prouve rien, message dédié et note « horaires incomplets ») et « aucun passage ce jour-là » (horaires complets) sont trois états distincts. Une action **Réessayer** relance l'import (hors plafond quotidien, action explicite) puis relit les horaires. Un arrêt sans aucun couple affiche « Choisissez un sens » au lieu d'un chargement infini.
- **Passages** : une course qui **termine** à l'arrêt (dernier indice de sa séquence) n'est pas un passage et n'est pas listée. Une course sans `direction_id` est du sens 0.
- **Après minuit** : la date « aujourd'hui » suit l'horloge (recalcul à chaque tick de 15 s) ; si la fiche reste ouverte, le jour affiché dans le passé passe à aujourd'hui et « jour précédent » reste désactivé.
- **Mode « choisir sur la carte »** : « Choisir cet arrêt » existe aux trois crans ; « Tous les horaires » y est masqué.
- **Changement d'heure** : les heures du service de la veille (au-delà de 24:00) sont mesurées depuis « midi moins 12 h » du jour de service (spécification GTFS) avec `ZonedDateTime` Europe/Paris, donc en durée écoulée. Comportement réel, testé sur le 29 mars et le 25 octobre 2026 : le 29 mars (jour de 23 h) un passage « 27:10 » du service du 28 s'affiche à 04:10 ; le 25 octobre (jour de 25 h) un « 27:10 » du 24 s'affiche à 02:10, et le service du 25 (origine 01:00) donne 03:10 le 26. **Les heures du jour lui-même (avant 24:00) sont prises telles quelles** : un passage entre 00:00 et 02:00 d'un jour de changement d'heure peut donc différer d'une heure de l'horloge murale. Non corrigé.

Écarts et points non faits :
- ~~Bouton « + Trajet » absent~~ : fait en C3 (§18).
- **Info trafic** : filtrée sur **la ligne seulement**, pas sur la ligne et l'arrêt (§3.3 demandait les deux) : le cache S4 des messages est par ligne.
- **Cran bas** : un bouton fermer (✕) a été ajouté au bandeau (sans lui, seul le retour système fermait la fiche à ce cran).
- **ABI** : `abiFilters` arm64-v8a seul ; un appareil 32 bits ou x86 ne peut pas installer cet APK (`-PtbmAllAbis` pour les autres). Si MapLibre ne se charge quand même pas, la carte passe au repli « sans fond de carte » au lieu de planter.- ~~« Ajouter à un trajet » omis~~ (fait en C3, §18) dans le détail d'une course : l'édition de trajet (S9a) n'a pas d'entrée préremplie (montée, ligne, sens) ; le câbler demanderait de modifier S9a. À reprendre avec C3.
- **Format des heures** : `HH:mm` comme le reste de l'application (les captures montrent « 10h25 »).
- **Cran moyen** : « Tous les horaires » est un bouton qui ouvre le plein écran, pas un extrait des prochains horaires.
- **Plage de dates** : aujourd'hui à 30 jours (le GTFS en contient souvent davantage).
- **Tracé de la course** : celui du couple, pas la sous-section exacte entre montée et terminus.
- **Non testé automatiquement** : le rendu MapLibre natif (comme en C1) ; le geste tactile de la poignée est testé isolément (`DetentDragTest`) et le câblage de l'écran réel par les actions sémantiques de la poignée (le geste tactile réel n'atteint pas le panneau sous Robolectric, cause non élucidée).
- **À vérifier sur appareil** : fluidité du tirage entre crans, TalkBack des crans et de la liste d'horaires, tailles de police agrandies.

## 18. Choix retenus pour C3 (16/12/2026, v0.13.0)

- **Q1 Position (révisé)** : permission d'exécution (COARSE + FINE) demandée **uniquement** au toucher de « Ma position » ; jamais à l'ouverture. Pas de BACKGROUND_LOCATION, `uses-feature` location non obligatoire, `ACCESS_WIFI_STATE` toujours retiré (`ManifestTest`). Position ponctuelle via `LocationManager.getCurrentLocation` (sans Play Services), délai 20 s, partagé entre fournisseurs fusionné/réseau/GPS ; gardée en mémoire du modèle de vue seulement, jamais stockée, loguée ni envoyée ; « Effacer ma position » la retire.
- **Refus** : message non bloquant, carte utilisable ; « Réessayer » (refus simple), lien vers les réglages de l'appli (refus définitif) ou de la localisation (désactivée) ; une demande interrompue n'est pas un refus.
- **Point bleu** avec cercle de précision, caméra au zoom 16. **« Arrêts proches de vous »** : 12 groupes de même nom au plus dans 600 m (remplacé par 300 m, voir spec 11 D2) (haversine), distance et lignes ; remplace la liste du centre de la carte tant qu'une position existe et qu'aucune fiche n'est ouverte.
- **« + Trajet »** (cran moyen seulement, absent en mode choisir) et **« Ajouter à un trajet »** (détail de course) : route `trip-new-from-stop?board=&line=&dir=` qui ouvre un **nouveau** trajet (pas de choix d'un trajet existant) avec formulaire d'étape ouvert, ligne, sens et montée préremplis. Descente non préremplie.
- **Écarts** : la carte ne se centre pas sur la position à l'ouverture (§3.2), seulement au toucher ; pas de suivi continu ; « + Trajet » est sous le titre, pas à côté d'une étoile (étoiles par couple) ; en mode choisir « Tous les horaires » est masqué donc le détail de course aussi.
- **À vérifier sur appareil** : rendu du point bleu et du cercle, délai GPS en intérieur (≈ 6,6 s par fournisseur si les trois sont actifs), boîte de permission HyperOS, TalkBack de la liste, retour sur la carte après enregistrement d'un trajet (aucune confirmation).
- **Tests** : 1 240 au total, `TripsFlowUiTest` et `TripsNavigationWiringTest` intermittents sous charge (passent seuls).

## 19. Choix retenus pour C4 (16/12/2026, v0.14.0)

Réponses prises sans question, selon l'option recommandée.

- **Carte d'un trajet (§3.5)** : fait. Elle partage l'état du détail (onglet, départ choisi, résultats : un seul calcul). Tracé = sous-tracé GTFS du couple entre montée et descente, couleur de la ligne ; marche en pointillé ; pastilles de montée (pleines) et de descente (évidées) ; bulle « Monter ici · <ligne> » ; feuille du bas = détail de 08 + prochains bus de chaque étape (le bus utilisé est repéré par une étoile) ; toucher une étape (liste ou pastille) = mise en avant + prochains passages de sa ligne à la montée ; onglet = autre itinéraire, les autres masqués. Pas de position vivante des bus.
- **« Sur la carte » dans l'étape (§3.6)** : fait, pour « Monter à » et « Descendre à », avec « Rechercher » à côté ; le sens et la ligne doivent être choisis. Descente : arrêts situés après la montée dans le sens (ordre des courses du GTFS). Sans ordre connu (pas d'horaires, montée absente des courses) : tous les arrêts de la ligne et un message.
- **§3.7** : « Voir sur la carte » dans la fiche d'un favori : fait. Dans une alerte de perturbation : non fait (C5). 
- **Écarts** : ordre montée/descente non revérifié à l'enregistrement ; pas de crans pour la feuille de la carte du trajet ; heures dans la feuille, pas dans la bulle.
- **Reste** : C5 ; vérification sur appareil (rendu natif, TalkBack).

## 20. Volet « arrêts proches » à trois crans (C6, 16/12/2026, v0.17.0)

Demande de KarmaKat : le volet des arrêts proches prenait la moitié de l'écran sans pouvoir être baissé, et « Ma position » centrait la carte sur un point caché par le volet. Maquette : `maquette-volet-carte.html`, **variante A** (volet classique) avec la **pastille flottante de la variante C** au cran réduit.

- **Crans** (état `MapUiState.nearbyDetent`, type `SheetDetent` réutilisé ; indépendant du cran de la fiche d'un arrêt) : **réduit** 88 dp au moins (ouverture, ne disparaît jamais ; davantage si le contenu mesuré est plus haut, police agrandie à 150–200 %, la hauteur mesurée de l'en-tête étant alors celle du cran et de la marge de caméra), **mi-hauteur** 45 % de l'écran, **plein écran** = écran moins la barre d'état, la barre de navigation, la barre de recherche (72 dp) et 84 dp pour le bouton flottant et la mention OSM. Hauteurs calculées par `PanelHeights` (pur, testé).
- **Poignée** : l'en-tête (barre + titre) se glisse ; un **toucher sur la barre** sans glisser change de cran (réduit -> mi-hauteur -> plein écran -> réduit, comme le bouton ▲/▼) ; la hauteur suit le doigt, puis **accroche au cran le plus proche** de la hauteur projetée (dernier déplacement × 6, comme la maquette). Animation de 280 ms. Retour système : descend d'un cran, puis quitte la carte.
- **Cran réduit** : pastille « 3 arrêts proches ▲ » (`plurals map_panel_pill`, cas « Aucun arrêt proche ▲ » et « Arrêts proches ▲ » tant que les arrêts ne sont pas lus) ; toucher = mi-hauteur. Les listes (`MAP_NEARBY_TAG`, `MAP_USER_NEARBY_TAG`) ne sont composées qu'aux deux autres crans.
- **Accessibilité** : bouton ▲/▼ de 48 dp (`clearAndSetSemantics` : « Agrandir / Réduire le volet des arrêts proches » + `stateDescription` « Volet réduit / à mi-hauteur / en plein écran ») qui enchaîne réduit -> mi-hauteur -> plein écran -> réduit ; la **pastille est une information, pas une action** (pas d'action sémantique : le bouton ▲/▼ est l'unique cible TalkBack pour agrandir) ; une fois « Ma position » trouvée, sa description devient « N arrêts à moins de 600 m » et c'est une zone vive (annonce) ; un bouton « Effacer ma position » (48 dp) reste accessible au cran réduit ; le titre aux autres crans est une zone vive qui annonce le cran (« Volet à mi-hauteur ») ; barre de poignée masquée à TalkBack ; « Ma position » annonce « Position centrée dans la zone visible » quand le suivi est actif.
- **« Ma position »** flotte au-dessus du volet (colonne : bouton, mention OSM, volet) et suit sa hauteur. Au toucher, la caméra centre le point bleu dans la zone **non masquée** : `CameraRequest.padding` = (haut : barre d'état + recherche, bas : hauteur du volet + barre de navigation), appliqué par MapLibre (`CameraPosition.padding`). L'écran rapporte la zone masquée (`onCoverChanged`) pour le **cran visé** (pas la hauteur animée : une seule valeur par cran) ; pour une fiche ouverte, la hauteur mesurée du panneau.
- **Suivi** (`MapUiState.following`) : actif après « Ma position » ; chaque changement de cran du volet des arrêts proches recentre la position avec la nouvelle marge, au zoom de la caméra demandée (celui de « Ma position », pas le dernier zoom rapporté par la carte, qui peut être périmé). Le suivi **s'arrête dès l'ouverture d'une fiche** (la fiche ne recentre donc rien), sur un geste de l'utilisateur sur la carte (`REASON_API_GESTURE`), un déplacement de caméra voulu ailleurs (recherche) ou « Effacer ma position ». Après une rotation ou un changement de thème, la caméra recréée applique la marge courante si le suivi est actif. Les déplacements voulus (recherche, arrêt choisi) centrent leur cible dans la zone visible (marge courante). Ce n'est **pas** un suivi GPS : la position reste ponctuelle (§18).
- **Écarts avec la maquette** : la pastille est dans le volet réduit de 88 dp (barre de poignée, pastille, bouton ▲), pas détachée des bords comme en variante C ; pas de puces d'arrêts au cran réduit (variante A) ; plein écran à ≈ 80 % de l'écran (le bouton « Ma position » et la recherche restent visibles) ; le recentrage se fait au cran atteint, pas pendant le glisser ; la barre de poignée se touche sur 28 dp de haut (toucher = cycle des crans, ajout hors maquette) ; la pastille n'est pas un bouton pour TalkBack (le ▲/▼ l'est) ; le cran réduit grandit avec la police (88 dp en police normale) ; pas d'animation de la carte (déplacement MapLibre `animateCamera` de 300 ms) synchronisée avec celle du volet.
- **Non testé automatiquement** : le rendu MapLibre natif (padding réel de la caméra, `REASON_API_GESTURE`) ; la fluidité du glisser sur appareil.
- **Tests** : `NearbyPanelHeightsTest` (hauteurs, accroche, barre de navigation, cran réduit mesuré), `NearbyPanelTouchTest` (toucher de la barre de poignée et de la pastille, en-tête mesuré à grande police), `MapNearbyPanelViewModelTest` (crans, marge, suivi), `MapNearbyPanelUiTest` (écran seul : ouverture réduite, pastille, ▲/▼, TalkBack, bouton flottant, marge, glisser), `MapNearbyPanelWiringTest` (vraie `MainActivity`) ; `MapWiringTest`, `MapPositionTripWiringTest` et `MapPositionScreenUiTest` adaptés (la liste apparaît après ▲).
