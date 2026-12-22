# 13 — Arrêts bus et tram : rattraper l'affichage de l'appli TBM

Statut : **validée par KarmaKat le 2026-12-22 (« tu fais tout d'un coup »).** Elle complète 09 et 11 et les remplace sur les points listés ici. Les questions du §5 sont tranchées par les propositions. Les tranches sont C10 (carte, pastilles, couleurs) et C11 (page d'arrêt) ; le découpage T1 à T5 du §6 est caduc, et aucune maquette n'est refaite : les captures TBM servent de modèle.

Demande de KarmaKat : que l'affichage des arrêts de bus et de tram colle au maximum à l'appli TBM officielle.

## 1. Sources et fiabilité

| Fichier (`carte/`) | Contenu | Origine | Fiabilité |
|---|---|---|---|
| `tbm-officielle-ligne34-clair.jpg`, `tbm-officielle-fiche-1-*`, `-2-*` | fiche d'arrêt de la 34 | téléphone de KarmaKat, 16/12 | forte |
| `captures/reference/applitbm/` (hors `carte/`) | zooms de carte | KarmaKat | recadrages probables des visuels App Store |
| `tbm-officielle/appstore-carte-marqueurs.jpg` (et `-zoom.png`) | marqueurs sur la carte, liste multi-modes | [App Store](https://apps.apple.com/fr/app/id1492096341) | visuel publicitaire : tailles non fiables |
| `tbm-officielle/appstore-fiche-tram-a.jpg` | fiche tram A, véhicule en direct | idem | idem |
| `tbm-officielle/appstore-favoris.jpg`, `-itineraire.jpg`, `-station-velo.jpg` | favoris, trajet, objet sélectionné | idem | idem |
| `tbm-officielle/keolis-carte-et-filtres.webp`, `keolis-fiche-arret.webp` | carte d'accueil, filtres, fiche multi-lignes | [communiqué Keolis, 07/2024](https://www.keolis.com/newsroom/actualites/keolis-bordeaux-metropole-mobilites-lance-sa-nouvelle-application/) | bonne, mais date de 2024 |
| `tbm-officielle/play-info-trafic.jpg` | écran Info trafic | [Google Play](https://play.google.com/store/apps/details?id=com.infotbm.tbm) | visuel publicitaire |
| `tbm-officielle/carbusnews-accueil.png` | accueil | [Car & Bus News, 07/2024](https://caretbusnews.fr/les-infos/reseau/bordeaux-metropole-a-son-app-tbm/) | peu utile |

Les captures de `tbm-officielle/` appartiennent à leurs auteurs : référence de travail, **ignorée par git** (absente d'un clone). Rapport de recherche détaillé : `carte/rapport-captures-tbm.md`.

« Maquettes » désigne ici : les maquettes validées de 09 (`carte/parcours-*`, `fiche-*`, `maquette-*`), `carte/maquette-volet-carte.html`, `carte/maquette-volet-arrets.html` (spec 11) et `carte/maquette-arrets-v2.html` (brouillon non validé).

## 2. Décalages sur la carte

### E1. Marqueurs d'arrêt selon le mode (priorité 1)

- **TBM** : tram = rond plein à la couleur de la ligne, lettre blanche. Bus = petit carré arrondi **bleu cyan** avec pictogramme de bus, **sans numéro**, identique pour toutes les lignes.
- **Maquettes** : aucune ne le fait. Maquettes de 09 : rond blanc cerclé de bleu pour tous. `volet-carte` : rond à la couleur de la ligne avec son code, bus compris. `arrets-v2` : point cerclé à la couleur de la ligne, bus compris. `volet-arrets` : aucun arrêt dessiné.
- **Code** : rond blanc cerclé de bleu pour tous (`ui/map/MapLibreSurface.kt`, `STOP_LAYER`), conforme aux maquettes de 09.
- **À faire** : deux marqueurs, choisis d'après `routeType` du GTFS (déjà en base, `GtfsRouteEntity`). Arrêt mixte tram et bus : marqueur tram. Cible tactile inchangée.

### E2. Arrêt commun à plusieurs trams (priorité 1)

- **TBM** : pastilles côte à côte (C D aux Quinconces). Plusieurs pastilles « B » proches : apparemment une par quai.
- **Code** : un point par quai, amas chiffrés jusqu'au zoom 16 (`CLUSTER_MAX_ZOOM`).
- **À faire** : marqueur tram à plusieurs lettres. La règle de regroupement de TBM est **supposée** ; proposition : regrouper les quais de même zone distants de moins de 30 m.

### E3. Arrêts de la ligne le long du tracé (priorité 1)

- **TBM** : fiche ouverte, les autres arrêts disparaissent. Ne restent que ceux de la ligne, en anneaux à sa couleur (centre blanc), l'arrêt courant plus gros.
- **Maquettes** : **déjà prévu** (`fiche-light-1`, `parcours-light-3`).
- **Code** : **non fait**. Le tracé coloré existe, sans aucun point ; les arrêts des autres lignes restent affichés en bleu ; l'arrêt choisi est un rond bleu.
- **À faire** : couche des arrêts du couple (séquence GTFS déjà en base, C2), masquage des autres arrêts tant que la fiche est ouverte.

### E4. Bulle du nom de l'arrêt (priorité 1)

- **TBM** : bulle à la couleur de la ligne, nom en blanc, près de l'arrêt courant.
- **Maquettes** : **déjà prévu**, et écrit dans 09 §3.3.
- **Code** : **non fait** (les bulles existent seulement pour les bus et « Monter ici »).

### E5. Tracés des trams en permanence (priorité 2)

- **TBM** : tracés fins à la couleur de chaque ligne sur la carte d'accueil, sans rien toucher.
- **Maquettes et code** : aucun tracé sans sélection.
- **À faire** : tracés des lignes A à F sur la carte d'exploration, masqués quand un couple est sélectionné.

### E6. Véhicule en direct (priorité 3)

- **TBM** : gros rond à la couleur de la ligne avec pictogramme du mode, halo, bulle « Proche » ou « 3 min » visible sans toucher.
- **Code** (C5) : disque avec pointe de cap, sans pictogramme ; texte au toucher seulement.
- **À faire** : pictogramme dans le disque. La bulle permanente est une question (Q4), car les minutes d'un véhicule donné ne sont pas toujours connues.

### E7. Détails de carte (priorité 3)

- Position : TBM ajoute un cône d'orientation au point bleu. Code : point et cercle de précision.
- « Arrêt accessible » : TBM le pose **sur la carte, en haut à droite** (les maquettes de 09 aussi). Code : puce dans la fiche.
- Retour : TBM a un bouton rond flottant en haut à gauche sur la fiche (maquettes aussi). Code : barre de recherche, puis ✕ et ↻ dans la fiche.

### E8. Aucune bulle de regroupement (décision de KarmaKat, 2026-12-22)

- **Constat** : les bulles chiffrées (nombre d'arrêts) encombrent la carte dézoomée.
- **À faire** : plus aucun amas, à aucun zoom. Sous le zoom 14 (`MIN_STOP_ZOOM`), aucun arrêt : seuls les tracés des trams restent. À partir du zoom 14, chaque marqueur est dessiné. Remplace « amas si dense » de 09.

## 3. Décalages des pastilles de ligne

### P1. Forme (priorité 1)

- **TBM** : tram = **cercle** ; bus = **carré** presque sans arrondi (rectangle si code long : 506, BATO) ; car et TER = coins très arrondis.
- **Maquettes** : `volet-carte` met A et B en cercle. `volet-arrets`, `arrets-v2`, maquettes de 09 : rectangle arrondi pour tout.
- **Code** : rectangle arrondi pour tout, au moins 44×32 dp (`ui/common/LineBadge.kt`).
- **À faire** : forme d'après le mode dans `LineBadge`, donc partout dans l'application. Widgets à traiter dans la même tranche ou à noter en écart.

### P2. Couleur du texte (question Q1)

- **TBM** : texte toujours blanc.
- **Maquettes** : blanc dans celles de 09 et `volet-carte` ; sombre (`#10300a`) dans `volet-arrets` et `arrets-v2`.
- **Code** : blanc ou sombre pour garantir un contraste de 4,5 (`domain/LineColors.kt`) ; le fond est parfois retouché. En thème sombre, fond éclairci de 30 %.
- Enjeu : blanc sur le cyan des lianes, environ 2,4:1, donc moins lisible en plein soleil.

### P3. Erreur dans `maquette-arrets-v2.html`

Le tram B y est violet (`.badge.tram`, `#8e3b9e`, et les points de carte). Il est rouge (`#E50040`) ; le violet est le tram A. Les marqueurs « B » et « C » que `rapport-arrets-v2.md` n'identifiait pas sont les arrêts des trams B et C.

## 4. Décalages de la fiche et des listes

### F1. Fiche d'un arrêt à plusieurs lignes (priorité 2)

- **TBM** : icône poteau, nom centré, rangée de **toutes les pastilles** (tram, puis bus, bateau, car) ; dessous « Prochains passages », **une ligne par passage** (pastille, destination, temps, chevron), groupées par ligne et sens.
- **Maquettes et code** : « Choisissez le sens », une rangée par couple avec 2 ou 3 temps et une étoile.
- Attention : le modèle TBM supprime l'étoile par sens, voulue en 09 §3.3 (question Q2).

### F2. Fiche d'une ligne (priorité 2)

| Élément | TBM | Maquettes de 09 | Code |
|---|---|---|---|
| Pastille | grande, à cheval sur le bord haut de la carte blanche | centrée dans la fiche | centrée dans la fiche |
| Terminus | tous (« → A / B ») | un sens, menu ▾ | un sens, menu ▾ « (2 sens) » |
| Passages | liste verticale : destination à gauche, temps à droite | encadré | temps côte à côte dans un encadré |
| Aucun passage | grande horloge et « Pas de passage prochainement. » | idem, avec « Dernier passage · prochain » | texte seul ; **dernier et prochain passage non faits** |
| Titre et pilule | « Prochains passages », « Temps réel » | absents | absents |

### F3. Marque du temps réel (question Q3)

- **TBM** : icône signal bleue à côté de **chaque** temps réel.
- **Code** : icône « pas de suivi » sur le théorique ; signal seulement pour « Proche ».
- **Proposition** : ajouter le signal sur le temps réel et garder la marque du théorique.

### F4. Perturbations (priorité 3)

- **TBM** (vu sur l'écran Info trafic seulement) : badge en bas à droite de la pastille, 4 états : interruption (croix rouge), perturbation (triangle orange), information (i bleu), normal (coche verte).
- **Code** : point rouge en haut à droite ; niveaux aucun, information, perturbation.
- **À faire** : reprendre le badge pour les états connus. À vérifier avant : l'API permet-elle de distinguer une interruption ?

### F5. Style général (question Q5)

- **TBM** : cartes blanches séparées sur fond gris très clair, accent bleu cyan.
- **Maquettes de 09** : proche de TBM, accent bleu foncé.
- **Code** : couleurs dynamiques Android (la fiche prend la teinte du fond d'écran), feuille d'un seul bloc grisé.

### F6. Tous les horaires (vu sur l'émulateur le 22/12, `tbm-officielle/emu-tous-les-horaires-tram-b.png`)

| Élément | TBM | TBMieux |
|---|---|---|
| Passages passés | visibles, grisés et barrés | listés sans distinction |
| Retard | heure prévue barrée, nouvelle heure à côté | « N min » en gras à la place de l'heure |
| Repère | séparateur « Prochains horaires » | aucun |
| Heure | « 18h **39** » | « 18:39 » |
| Ligne | terminus seul, sans filet | « → terminus », filet entre les lignes |
| Heure choisie | bleu cyan, rangée défilée jusqu'à elle | rangée restée à 0h (bug, corrigé par C9) |
| Info trafic | « Aujourd'hui », encadré coloré avec icône | titre et texte simple (messages non comparables : TBMieux était en mode démo) |

## 5. Questions (tranchées le 2026-12-22 : la proposition de chacune est retenue)

- **Q1. Texte des pastilles** : blanc comme TBM, ou sombre quand le contraste est faible ? Proposition : blanc, comme TBM.
- **Q2. Arrêt à plusieurs lignes** : liste par passage comme TBM (favori à un toucher de plus), ou liste actuelle par sens avec étoiles ? Proposition : présentation TBM, étoile dans la fiche de la ligne.
- **Q3. Temps réel** : ajouter l'icône signal à chaque temps réel ? Proposition : oui.
- **Q4. Véhicule en direct** : bulle permanente, ou au toucher comme aujourd'hui ? Proposition : au toucher.
- **Q5. Couleurs** : abandonner les couleurs dynamiques au profit du blanc, gris et cyan ? Proposition : oui, au moins sur la carte et les fiches.

## 6. Découpage proposé (non inscrit dans 06 tant que non validé)

| Tranche | Contenu | Terminée quand |
|---|---|---|
| T1 | E3, E4 (déjà validés en maquette) | fiche ouverte : anneaux de la ligne, bulle du nom, autres arrêts masqués |
| T2 | P1, E1, E2 | tram rond, bus carré, sur la carte et dans les pastilles |
| T3 | F2, F3 | fiche d'une ligne conforme au tableau F2 |
| T4 | F1 (après Q2) | fiche multi-lignes |
| T5 | E5, E6, E7, F4, F5 | au cas par cas |

Avant chaque tranche visuelle : mettre la maquette à jour et la faire valider (workflow §6). La couche MapLibre n'est pas testable sous Robolectric : E1 à E6 se vérifient sur le téléphone, avec des tests sur le modèle transmis à la carte.

## 7. Non trouvé

Thème sombre officiel, seuils de zoom, effet d'un toucher sur un marqueur de bus, horaires théoriques, états d'erreur, perturbation sur la carte ou la fiche, recherche d'un arrêt.

Captures à faire sur le téléphone, par priorité :
1. La carte au même endroit (Quinconces) à 4 ou 5 niveaux de zoom.
2. Un arrêt de bus touché, puis un arrêt de tram.
3. La fiche entière d'un arrêt à plusieurs lignes.
4. Une ligne de tram et une ligne de bus sélectionnées, dézoomées jusqu'au terminus.
5. Un véhicule en direct, avant et après l'avoir touché.
6. La même fiche en thème sombre.
7. Des horaires théoriques et une ligne perturbée.
