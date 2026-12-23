# Rapport : carte et arrêts, référence TBM officielle et maquette v2

Date : 2026-12-18. Branche : `slice/c7-volet-arrets`. Aucun fichier de code, de test, de spec ni de CLAUDE.md modifié ; aucun commit, aucune publication.

## 1. Ce que la référence montre

Sources lues : `specs/captures/reference/applitbm/Capture d'écran 2026-12-18 181302.png` et `... 181614.png` (zooms de carte), `specs/carte/tbm-officielle-fiche-1-carte-et-horaires.jpg`, `tbm-officielle-fiche-2-horaires-trafic.jpg`, `tbm-officielle-ligne34-clair.jpg` (ces trois JPG sont dans `specs/carte/`, pas dans `applitbm/`).

1. **Le nom de l'arrêt est le premier niveau** : gros titre gras, avec à gauche la pastille de ligne (carré vert, chiffre blanc, grand) et dessous la direction en gris « → TALENCE Peixotto ». L'action secondaire (favori) est un bouton rond à droite, pas un élément de contenu.
2. **La carte passe derrière le volet** : le tracé de la ligne est dessiné en couleur de ligne (vert pour le 34, violet pour le tram), chaque arrêt est un point cerclé, l'arrêt courant a un gros point blanc et une bulle colorée avec son nom. La position de l'utilisateur est un point bleu.
3. **Les boutons flottants sur la carte** (retour rond en haut à gauche, pilule « Arrêt accessible » en haut à droite) sont translucides et en blanc : rien ne concurrence le volet.
4. **Les passages sont un bloc à part, avec un état vide explicite** : « Pas de passage prochainement. » avec une horloge dans un cercle. Le sélecteur de date et les heures en pastilles (heure choisie en bleu plein) sont dans « Tous les horaires », plus bas.
5. **La fraîcheur est toujours visible** : pilule « Mis à jour : 31 s » sur « Tous les horaires », et pilule « Temps réel » (icône signal) sur « Prochains passages ».
6. **Un encart d'information réseau** (fond bleu très clair, icône info, texte court) sert aux messages du jour, séparé des horaires.
7. **Textes très grands** : titres d'arrêt et de section en gras large, passages en gros ; hiérarchie claire, peu de couleurs hors ligne et accent bleu.
8. **Les deux zooms de `applitbm/`** montrent les marqueurs par type : pastilles de tram violettes avec lettre (A), pilule « Proche » violette, marqueurs rouges « B » et violets « C » (rôle non identifié, probablement services ou parkings : à confirmer). **Pas de capture sombre** dans le dossier : le thème sombre officiel n'est pas documenté.

## 2. Écarts avec notre existant

- **Arrêts sur la carte** : notre maquette v1 (`maquette-volet-arrets.html`) ne montre pas les arrêts sur le fond de carte, alors que la référence les dessine avec la couleur de ligne. La v2 les ajoute.
- **Texte des pastilles** : la référence écrit en blanc sur vert ; notre charte écrit en sombre (`#10300a`) sur `#6fb82e`. Blanc sur `#6fb82e` donne un contraste d'environ 2,5:1 (calcul WCAG) : notre choix tient, à confirmer avec la vraie couleur GTFS.
- **Fraîcheur** : la référence affiche « Mis à jour » en permanence ; notre règle (widgets, §4 de la spec 11) n'affiche « màj » qu'au-delà de 5 min. C'est la seule capture qui contredit une règle de présentation (pas une des D1 à D11).
- **Libellés vides** : référence « Pas de passage prochainement. » ; notre « Aucun passage prévu ».
- **Incohérences dans notre base** (à trancher, pas dans la référence) :
  - indisponible : spec 11 §4 dit « Passages indisponibles », alors que les widgets, les favoris et `UnavailableNotice` disent « Données indisponibles » ;
  - zoom : spec 11 D4 dit « Zoomez pour voir les arrêts de la zone », alors que `MapModels.kt` dit « Zoomez pour voir plus d'arrêts » ;
  - date : spec 11 écrit « màj HH:mm », alors que les favoris écrivent « màj il y a X min ».
- **Trop chargé ?** Notre volet a deux directions et trois passages par arrêt, avec plusieurs arrêts : plus dense que la référence (qui montre une seule fiche). La v2 garde la densité de la v1, avec des cartes de hauteur fixe et une liste coupée en bas (défilement).
- **Perturbation** : la référence a un encart texte ; notre spec ne prévoit que le point rouge (S4). La v2 propose un texte court sous la direction, à confirmer.

## 3. Choix proposés pour la maquette v2 (`specs/carte/maquette-arrets-v2.html`)

- Fond de carte abstrait (aplats et routes, aucun tracé réel, aucune tuile) avec les arrêts en points à la couleur de ligne ; l'arrêt le plus proche est plus gros.
- « Dans la zone » : rectangle pointillé = zone visible, arrêts triés par distance au centre.
- Sept téléphones : clair et sombre pour « Proches » et « Dans la zone » ; clair pour la perturbation (point rouge + texte) ; sombre pour les états vides et indisponibles (ancien grisé) ; clair pour « Dans la zone » sous le zoom 14 (bandeau sur la carte + volet vide).
- Charte reprise des widgets (`--card`, `--muted`, `--accent` `#0b5cad`/`#7db4ee`, `--err`, pastille `#6fb82e` à texte sombre) et des maquettes carte (`--map`, `--water`, `--park`). Polices nommées, non chargées : aucune ressource externe. Vérification : balises équilibrées, aucun lien ni script externe. **Non rendue visuellement** (pas de navigateur lancé, par consigne).
- Placeholders assumés : couleurs de lignes (34 vert, B violet), noms de quais et terminus fictifs, données horaires inventées (comme la v1).
- Pas d'éléments de la référence : pas de logo, pas de nom, pas d'icône officielle, pas de bloc « Tous les horaires » ni « Info trafic » dans le volet (hors périmètre de la spec 11).

## 4. Questions ouvertes pour KarmaKat (à trancher avant d'implémenter)

1. **Fraîcheur** : « màj » toujours affiché (comme la référence) ou seulement au-delà de 5 min (règle actuelle des widgets) ? Ce choix touche aussi les widgets.
2. **Textes d'état** : harmoniser « Passages indisponibles » / « Données indisponibles », « Aucun passage prévu » / « Pas de passage prochainement », et le message de zoom (spec D4 contre `MapModels.kt`). Quel texte garder partout ?
3. **Arrêts sur la carte et perturbation** : afficher les points d'arrêt sur le fond de carte (à partir du zoom 14) ? Et, en cas de perturbation, un texte sous la direction en plus du point rouge ?

Pour information, sans décision requise tout de suite : couleur réelle de la ligne 34 et du tram (GTFS `route_color`) pour remplacer les placeholders ; texte blanc ou sombre sur la pastille (contraste) ; capture du thème sombre officiel et de la liste des arrêts proches de l'appli officielle (manquantes, voir ci-dessous).

## 5. Captures manquantes

- Thème sombre officiel (aucune capture).
- Liste « arrêts proches » ou « arrêts autour » de l'appli officielle (on n'a que la fiche d'un arrêt et des zooms).
- Un zoom de carte avec plusieurs arrêts et la pastille de ligne, et un cas de perturbation.
- L'état vide et l'état « données indisponibles » de l'appli officielle.
- Le rôle des marqueurs B et C rouge et violet (légende).
