# 08 — Trajets, itinéraires et horaires de correspondance

Statut : **spec validée par KarmaKat le 2026-12-15** à partir de maquettes cliquables (`trajets/maquette-parcours.html`, ouvrable dans un navigateur). À réaliser **après** les tranches en cours (S7, S8 et suivantes), comme nouvelle tranche (proposition : « S9 Trajets »). Elle remplace l'idée de « favoris par plage horaire » et des « jeux matin/soir » (abandonnés).

Les heures, lignes et arrêts des captures sont des exemples inventés. Les captures sont dans `trajets/captures/` (clair et sombre pour chaque écran).

## 1. Concepts

- **Trajet** : un but, par exemple « Aller travail » ou « Retour maison ». Nom libre, modifiable. Contient 1 à 3 itinéraires et une plage d'activation. Les trajets ont un **ordre fixe** (réordonnable dans la liste), qui est celui du widget.
- **Itinéraire** : une suite d'**étapes** pour aller du départ à l'arrivée. Au moins 1 étape, pas de maximum fixé (3 vues dans les maquettes).
- **Étape** : une ligne, un arrêt de montée, un sens, un arrêt de descente et, à partir de la 2e étape, une **marge de marche** en minutes (réglable à la création, défaut 2 min, choix 0, 1, 2, 3, 5, 10). Décidé par KarmaKat le 2026-12-15. Le favori simple actuel (arrêt + ligne + sens) est le cas d'un trajet à 1 itinéraire et 1 étape sans arrêt de descente : à migrer sans perte.
- **Plage d'activation** (une par trajet en v1) : jours de la semaine, heure de début, heure de fin, fuseau Europe/Paris, horloge injectable. Un trajet est **actif** si le jour et l'heure tombent dans la plage ; une plage vide (aucun jour) est refusée à l'enregistrement. Raccourcis dans l'écran de création : Matin (6:30–12:00), Soir (16:30–20:00), Toute la journée ; ils ne font que préremplir la plage.

## 2. Règles d'affichage

- Ordre des trajets **jamais modifié** par l'heure. Seule change la mise en avant.
- Trajet actif : affiché en grand avec ses itinéraires. Trajet inactif : une version atténuée (opacité réduite, texte plus petit), sans heures détaillées.
- Plages qui se chevauchent : les deux trajets sont actifs. Aucun actif : tous atténués.
- Dans un trajet actif, l'itinéraire à l'**arrivée la plus tôt** est marqué en vert (et ★ dans le détail). Les autres en couleur neutre. En cas d'égalité, le premier de la liste.
- Une étape n'est écrite **qu'une fois** : la ligne n'apparaît que par sa pastille (numéro ou lettre dans la couleur de la ligne), jamais répétée en texte.
- Les chiffres ont un sens précis : **départ** = heure à laquelle on monte (avec « dans N min »), **trajet** = durée totale jusqu'à l'arrêt d'arrivée, attentes comprises, **arrivée** = heure à l'arrêt d'arrivée.

## 3. Écrans

### 3.1 Écran 1 — Mes trajets

Liste des trajets dans l'ordre du widget. Chaque carte : nom, nombre d'itinéraires, jours et plage, pastilles des lignes de chaque itinéraire. Bouton « + Créer un trajet » en bas. Toucher une carte ouvre son édition (écran 2). Texte d'aide en haut. État vide : message et bouton de création.

| Clair | Sombre |
|---|---|
| ![](trajets/captures/light-1-liste.png) | ![](trajets/captures/dark-1-liste.png) |

### 3.2 Écran 2 — Créer ou modifier un trajet

Trois cartes, dans cet ordre :

1. **Nom** (champ texte, modifiable).
2. **Itinéraires (1 à 3)** : une carte par itinéraire avec « Supprimer » (masqué s'il n'en reste qu'un) ; ses étapes (pastille, arrêt de montée en gras, « sens X · descendre à Y », bouton ✕ avec libellé « Supprimer l'étape ») ; « + Ajouter une étape » ouvre un formulaire en ligne : Ligne, Monter à (préselection : arrêt de descente de l'étape précédente), Sens, Descendre à, Marge de marche avant cette étape (sauf pour la 1re étape), puis « Ajouter l'étape » / « Annuler ». « + Ajouter un itinéraire » est masqué à 3 itinéraires.
3. **Quand ce trajet est prioritaire** : raccourcis, sept pastilles de jours (L M M J V S D, état pressé annoncé), heure de début et de fin, phrase récapitulative (« Prioritaire lundi, mardi… de 16:30 à 20:00. Hors plage, le trajet reste à sa place, atténué. »).

Bouton « Enregistrer le trajet » en bas.

| Clair | Sombre |
|---|---|
| ![](trajets/captures/light-2-creation.png) | ![](trajets/captures/dark-2-creation.png) |
| ![](trajets/captures/light-2b-etape.png) | ![](trajets/captures/dark-2b-etape.png) |

Dans la vraie appli, les listes Ligne / Arrêt / Sens viennent du référentiel (lines-discovery et stoppoints-discovery, voir 04) : recherche par nom d'arrêt, regroupement des homonymes (voir S2). Le « Sens » et l'arrêt de descente doivent être cohérents avec la course (arrêt de descente situé **après** l'arrêt de montée dans le sens choisi).

### 3.3 Écran 3 — Résultat (widget et détail)

Haut : aperçu du widget, trajets dans l'ordre fixe. Bas : **détail du trajet** (c'est l'« option 2 » retenue) :

- onglets **1, 2, 3** (un par itinéraire) avec l'heure d'arrivée de chacun, ★ sur le plus rapide ;
- les étapes : pastille, arrêt de montée et heure de départ, « → arrêt de descente et heure d'arrivée », durée de l'étape ; entre deux étapes « Correspondance : attente N min » ;
- pied : « Départ HH:MM (dans N min) · trajet N min » et arrivée en vert ;
- boutons **‹ Précédent** et **Suivant › HH:MM** pour parcourir les départs de l'itinéraire choisi ; « Précédent » désactivé au premier départ, « Suivant » désactivé au dernier disponible.

| Clair | Sombre |
|---|---|
| ![](trajets/captures/light-3-resultat.png) | ![](trajets/captures/dark-3-resultat.png) |

Le widget compact (pastilles, départ + délai, durée, arrivée) est celui de la partie haute de cet écran ; toucher un trajet du widget ouvre le détail dans l'appli.

## 4. Données et calculs

Source : API SIRI-Lite (voir 04). Vérifié le 2026-12-15 sur la ligne 1 :

- `stop-monitoring` donne le prochain passage à l'arrêt de montée avec `DatedVehicleJourneyRef` (ex. `bordeaux:ServiceJourney:b_268435545_15`).
- `estimated-timetable` (paramètres **`LineRef` et `DirectionRef` obligatoires**, sinon « Invalid line ref: null » puis « Invalid direction ref: null ») renvoie toutes les courses de la ligne dans le sens, ~120 Ko, 10 courses, ~47 à 55 arrêts chacune, avec `AimedArrivalTime` / `ExpectedArrivalTime` à chaque arrêt.
- Le lien : `VehicleJourneyRef` = `DatedVehicleJourneyRef` + `:LOC`. Même arrêt, même rang, même heure prévue (testé sur 4 courses).

Calcul d'un itinéraire : pour chaque étape, trouver la course au départ de l'arrêt de montée, lire l'heure d'arrivée à l'arrêt de descente ; l'étape suivante prend la **première course partant à l'arrêt de correspondance à l'heure d'arrivée précédente + la marge de marche de cette étape, ou après**. L'attente affichée = écart entre l'arrivée et ce départ, marge comprise (« attente N min (marge M min comprise) »). Les départs « précédent / suivant » = course précédente / suivante à la première étape, la chaîne est recalculée.

Contraintes : une requête `estimated-timetable` par couple ligne + sens distinct, mutualisée entre trajets, mise en cache courte ; jamais en boucle ; seulement quand un trajet actif ou son détail est affiché. Une réponse invalide ne vide pas le cache. Aucune marge de sécurité supplémentaire au-delà de celle choisie par l'utilisateur.

## 5. Thèmes (clair et sombre)

Couleurs de la maquette, à reprendre en couleurs dynamiques Material 3 si possible, sinon ces jetons :

| Jeton | Clair | Sombre |
|---|---|---|
| Fond de l'écran | #EEF1F6 | #0C1118 |
| Surface (carte du widget) | #FFFFFF | #18212C |
| Surface secondaire | #F1F4F9 | #202B38 |
| Texte | #14202E | #E8EEF6 |
| Texte secondaire | #5A6878 | #9AA8B8 |
| Contour | #D5DCE6 | #2F3C4C |
| Accent | #0B5CAD | #7DB4EE |
| Arrivée la plus tôt (texte / fond) | #1B7A3D / #DFF3E5 | #6FD08C / #1D3B29 |
| Pastille tram / bus | #7B2A86 / #0B5CAD | #D79BE0 / #7DB4EE |

Les couleurs officielles des lignes TBM (voir « Ajouts voulus » du plan) remplacent les deux couleurs de pastille quand elles seront disponibles, avec une variante sombre contrastée. Le trajet inactif est atténué par opacité (≈ 55 %) : vérifier que le contraste reste lisible sur le Redmi Note 13 en plein soleil.

## 6. Accessibilité et textes

- Tous les textes dans `strings.xml`. Chaque ligne du widget et du détail a une description TalkBack complète, en un seul bloc (`clearAndSetSemantics`), par exemple : « Retour maison, itinéraire 1, ligne A puis ligne 34, départ à 18 h 14 dans 4 minutes, arrivée à 18 h 57, 43 minutes de trajet, le plus rapide. »
- Zones tactiles ≥ 48 dp ; les onglets d'itinéraires, les jours et les boutons ‹ › ont un libellé et un état (sélectionné / pressé / désactivé).
- Tests de câblage obligatoires : toucher un trajet → édition ; toucher un trajet du widget → détail ; onglet 1/2/3 → itinéraire affiché ; ‹ › → départ affiché ; enregistrer → liste mise à jour.

## 7. Migration

Les favoris actuels deviennent des trajets à 1 itinéraire, 1 étape, sans plage (toujours « actif »). Migration Room versionnée avec schéma exporté et test ; jamais destructive.

## 8. Doutes et ce que je n'arrive pas à exprimer

1. **Marge de marche** : tranchée (réglable par étape, défaut 2 min). Reste à voir sur le terrain si une marge par étape suffit ou si un réglage global par défaut est utile.
2. **Fin de service** : tranché, on improvise : plus de départ suivant = bouton « Plus de départ » grisé ; itinéraire sans course = ligne grisée « Aucun départ », sans casser la mise en page ; un trajet sans aucun départ reste à sa place en grisé.
3. **Temps réel absent** : si une course n'a pas d'heure prévue (voir 04, point 2), l'heure théorique doit être affichée comme telle (marquage à définir). Même sujet que « passages sans heure estimée », encore en attente de décision.
4. **Chevauchement de plages** : décidé (les deux actifs), mais la hauteur du widget peut exploser avec 2 trajets actifs de 3 itinéraires. La limite de taille et le défilement du widget sont à tester sur appareil.
5. **Taille du widget** : accepté par KarmaKat : si les itinéraires ne tiennent pas dans une petite taille, tant pis, il ne placera que les trajets qui l'intéressent. Aucune adaptation à prévoir en v1 ; à constater sur le téléphone.
6. **Une plage par trajet** : suffisant pour KarmaKat aujourd'hui ; plusieurs plages (« lun-ven matin, samedi plus tard ») ne sont pas dans cette spec.
7. **Poids des données** : ~120 Ko par ligne et sens, plusieurs étapes par itinéraire, plusieurs itinéraires : le coût en données mobiles et en batterie à l'actualisation du widget n'est pas mesuré. À mesurer avant de fixer la fréquence.
8. **Heures « dans N min »** : se recalculent à chaque redessin ; au-delà du cache, elles peuvent paraître fausses entre deux actualisations. À traiter comme les minutes du widget actuel.
9. **Cohérence 0/1 des sens** entre `lines-discovery` et les réponses : vérifiée seulement sur la ligne 1.
10. **Maquette** : les horaires des départs suivants y sont simulés (+15 min). Le vrai comportement dépend des courses réelles.

## 9. Maquette

`trajets/maquette-parcours.html` : fichier unique, s'ouvre dans un navigateur, thème clair/sombre par bouton. Une version publiée existe aussi : https://claude.ai/artifact/Xs78HLKd2rmBrVj7nXYsNg (accès réservé à KarmaKat). Les captures de `trajets/captures/` ont été prises dessus à l'échelle ×2.
