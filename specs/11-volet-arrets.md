# 11 — Volet des arrêts : proches et dans la zone

Statut : **spec rédigée le 2026-12-18** à partir de la maquette `carte/maquette-volet-arrets.html` (validée par KarmaKat : même présentation que les widgets, deux onglets à côté du bouton ▲/▼). Elle complète **09 (§3.2 et §20)** et ne les remplace pas. Tranches : **C7** (onglet « Proches », regroupé, avec passages) et **C8** (onglet « Dans la zone »). Fiches : `specs/tranches/C7.md`, `specs/tranches/C8.md`.

Les heures, distances et noms de la maquette viennent de l'échantillon GTFS (`specs/exemples/gtfs/`) ; les distances et les minutes sont inventées.

## 1. Constat (v0.19.3)

- Le volet « Arrêts proches » (cran mi-hauteur, `NearbyContent`) liste **une ligne par quai** (`nearestStops`, sans regroupement par nom) : deux quais « Avenue du Chut » apparaissent en deux lignes, ce sont les doublons que KarmaKat a vus. Le volet « Ma position » (`UserNearbyContent`) regroupe déjà par nom (`nearbyGroups`), mais n'affiche que les lignes des arrêts, sans direction ni passage.
- Aucune direction, aucun passage dans la liste : il faut ouvrir la fiche (un clic de plus) pour savoir quand passe le bus.

## 2. Objectif

Le volet des arrêts devient une liste **par arrêt** (un nom, une distance), avec **une ligne par direction** et **les trois prochains passages**, comme les widgets. Toucher un passage ouvre le **détail de cette course à cet arrêt** (un clic en moins). Un second onglet, **« Dans la zone »**, liste les arrêts de la zone visible de la carte dans la même présentation.

## 3. Décisions

Les choix ci-dessous sont ceux de la spec. Ceux marqués **(à valider)** peuvent être changés par KarmaKat avant la tranche correspondante.

| # | Sujet | Décision |
|---|---|---|
| D1 | Regroupement | Par nom normalisé, comme `nearbyGroups` (recherche S2). Le groupe garde le nom de son quai le plus proche et sa **distance = celle du quai le plus proche**. Ses directions sont l'union des couples de tous ses quais. |
| D2 | Origine de l'onglet « Proches » | Centre de la carte, comme aujourd'hui (8 arrêts au plus, `MapDefaults.NEARBY_COUNT`). Si « Ma position » est trouvée, l'onglet liste les arrêts autour de la position (12 au plus, `NearbyDefaults.LIMIT`), même présentation. **Rayon maximal de 300 m** (`NearbyDefaults.RADIUS_METERS`, une seule constante pour les deux listes ; 150 m en une ligne), appliqué quai par quai avant le regroupement : seuls les quais dans le rayon entrent dans le groupe (un homonyme à plusieurs kilomètres n'y entre pas, ni ses passages), et la distance du groupe est celle du quai gardé le plus proche (D1), en plus des plafonds ; rien dans le rayon : message vide existant (« Aucun arrêt à afficher. » au centre, message habituel pour « Ma position »). **Valeur à valider par KarmaKat** (constat sur téléphone : des arrêts à 700 m). **(à valider)** |
| D3 | Onglet « Dans la zone » | Arrêts dont la position est **dans les limites visibles** de la carte. Triés par distance au **centre** de la carte. Regroupés comme en D1. 30 groupes au plus ; au-delà, la mention « 30 premiers arrêts : zoomez pour resserrer la zone ». **(à valider)** |
| D4 | Zoom trop faible | Sous `MapDefaults.MIN_STOP_ZOOM` (14), la carte affiche des groupes à chiffres (le nombre d'arrêts dans un rond), sans arrêts individuels (y compris l'arrêt sélectionné) et **sans pastille** sur la carte. « Zoomez pour voir les arrêts de la zone » est le texte de l'onglet « Dans la zone » (D11) sous ce zoom. |
| D5 | Libellé de direction | Le même que la fiche : `Couple.label` (terminus du GTFS, sinon le libellé générique de `DirectionResolver`, « Aller » / « Retour »). Affichage « → libellé ». |
| D6 | Passages | Un appel stop-monitoring **par quai**, par la même voie que la fiche (`DepartureCache` / `RefreshDepartures`, 3 requêtes en parallèle au plus, 15 s minimum entre deux appels pour un même quai). |
| D7 | Quels arrêts ont des passages | Les **8 premiers groupes** de la liste ont leurs passages chargés. Au-delà, la ligne montre le nom, la distance, les lignes et « Touchez l'arrêt pour les passages » (la fiche les charge). **(à valider)** |
| D8 | Rafraîchissement | À l'ouverture du volet (cran mi-hauteur ou plein écran), au changement d'onglet, et en boucle **tant que le volet est visible** et l'écran au premier plan, au délai de « Actualisation automatique à l'écran » (Réglages, borne basse 15 s). |
| D9 | Passage choisi | Toucher un passage ouvre le **détail de la course** à cet arrêt, avec la fiche d'arrêt dessous (`openCourse`). Le passage temps réel est apparié aux horaires GTFS du jour (`matchRealtime`). Sans appariement, la fiche de l'arrêt s'ouvre sur ce couple, sans détail. |
| D10 | Toucher le reste de la carte d'arrêt | Le nom, la distance ou l'espace vide ouvrent la **fiche d'arrêt** (comportement actuel). |
| D11 | Bascule | Deux onglets (`Proches` / `Dans la zone`) dans l'en-tête du volet, à gauche du bouton ▲/▼ ; le titre séparé « Arrêts proches » disparaît (les onglets portent le nom). |
| D12 | ↻ retiré du volet | Le volet n'a pas de bouton ↻ : le rafraîchissement est automatique (boucle de 30 s, D8) ; le bouton de rafraîchissement est réservé au widget. Décision de KarmaKat, après C7. |
| D13 | Textes d'état | Alignés sur le widget : « Données indisponibles » (échec, voix « données indisponibles »), « Aucun passage prévu » (aucun passage). |
| D14 | Pas de ↻ ni de « màj » | Le bouton de rafraîchissement (↻) et l'heure de mise à jour (« màj HH:mm ») n'existent que dans le widget. Le volet « Proches » ne les affiche pas : il se met à jour seul toutes les 30 s. |

## 4. Présentation

Reprise des maquettes validées : widgets (`specs/widgets/maquette-widgets.html`) et volet carte (`specs/captures/maquettes/maquette-volet-carte-1-*.png`).

- **Carte d'arrêt** : une carte grise arrondie par arrêt (fond de carte), en-tête « nom » en gras, distance à droite (une seule fois). Pas de bouton ↻ (le rafraîchissement est automatique). Entre deux cartes : 8 dp.
- **Ligne de direction** : libellé « → Terminus » sur une ligne, puis une rangée : pastille de ligne (`LineBadge`, couleur officielle), premier passage en gros (`20 sp`, unité `12 sp`), deux suivants en `15 sp`. Pas de « màj HH:mm » sur le volet (D14).
- **Séparateur** : filet fin entre deux directions d'un même arrêt.
- **Règles de passage** (reprises des widgets et de S3) : minutes arrondies vers le bas ; « Proche » sous 1 min ; HH:mm à partir de 60 min ; horaire théorique (`~HH:mm`) quand il n'y a pas de temps réel ; horloge rouge pour un passage en retard ; **point rouge** sur la pastille en cas de perturbation (S4).
- **Données anciennes** : plus de 15 min, la ligne est grisée (opacité réduite), comme le widget ; « Aucun passage prévu » si le quai n'annonce rien.
- **Échec** : si stop-monitoring ne répond pas, la ligne affiche « Données indisponibles » (même texte que le widget) et le nom reste ; le cache précédent, s'il existe, reste affiché grisé.
- **Thèmes** : clair et sombre, couleurs de `MaterialTheme` (tokens), pas de couleur en dur hors pastilles.

## 5. Données

- **Groupes** : `nearbyGroups` (existant) pour « Proches » et pour « Ma position » ; nouvelle fonction pure `zoneGroups(stops, bounds, origin, cap = 30)` pour « Dans la zone » (C8).
- **Couples d'un arrêt** : la logique de `MapViewModel.buildCouples` (privée aujourd'hui) passe dans le domaine, pour être testée sans ViewModel et réutilisée par le volet. Un groupe = union des couples de ses quais, sans doublon (`CoupleKey`).
- **Passages** : `DepartureCache.observe(stopPointRefs)` pour l'affichage, `RefreshDepartures` pour l'écriture (plafond de charge et 3 en parallèle déjà en place).
- **Limites visibles** (C8) : la carte doit remonter les limites visibles (sud-ouest, nord-est) à chaque fin de mouvement, en plus du centre et du zoom (`onCameraIdle`) : MapLibre `projection.visibleRegion`. À vérifier sur appareil (rendu natif, non testé automatiquement).

## 6. Accessibilité

- Une carte d'arrêt est **un seul élément TalkBack** pour le nom et la distance : « Avenue du Chut, à 120 mètres. Ligne 34 vers Mérignac Les Pins : 4 minutes, puis 11 minutes, puis 23:20. » Les pastilles ne sont pas annoncées séparément.
- Chaque passage touchable est un bouton (« Ouvrir le détail de la course, ligne 34 vers Mérignac Les Pins, 4 minutes »).
- Onglets : rôle `Tab`, état sélectionné annoncé ; le bouton ▲/▼ garde sa description actuelle (C6, §20).

## 7. Tests de câblage (obligatoires, §10)

- Toucher un passage → détail de la course (et retour à la fiche au cran conservé).
- Toucher le nom d'une carte → fiche d'arrêt ; toucher une carte sans passage → fiche.
- Bascule d'onglet → la liste de la zone remplace celle des proches ; la zone sous le zoom 14 affiche le message.
- Deux quais de même nom → une seule carte, distance du plus proche.
- Passages : un seul appel par quai et par 15 s ; 3 en parallèle au plus ; un échec garde le cache.

## 8. Points restants (à traiter pendant C7/C8, pas maintenant)

- **Doublons existants** : la vérification sur appareil reste à faire (les noms du référentiel sont-ils identiques pour les deux quais ? le regroupement par nom normalisé suffit-il ?).
- **Sens 1 / sens 2** et **« quai à X m »** : hors de la liste (KarmaKat, 18/12).
- **Libellés de direction** (D5) : vérifier sur les données du GTFS réel que le terminus est toujours disponible ; sinon « Aller / Retour ».
- **Détail de course depuis le volet** (D9) : l'appariement temps réel ↔ GTFS du jour doit être vérifié sur un cas réel (course de nuit, changement de service).
- **Charge réseau** : les 8 premiers groupes, deux quais chacun au plus, donc jusqu'à 16 appels par cycle de 15 s en pire cas, en parallèle de 3 ; à mesurer sur appareil.
