# 12 — Position des bus sur la carte (C5)

Statut : rédigée le 22/12/2026. KarmaKat a demandé d'implémenter sans autre validation : les choix ci-dessous sont des choix par défaut, à corriger après essai. Remplace le §11 de la spec 09.

## 1. Source (vérifiée le 22/12/2026)

- GTFS-Realtime `VehiclePositions` : `GET https://bdx.mecatran.com/utw/ws/gtfsfeed/vehicles/bordeaux?apiKey=<clé open data publique déjà utilisée>`, protobuf, environ 70 Ko, tout le réseau (489 véhicules observés).
- SIRI `vehicle-monitoring` : 404, non utilisé.
- Champs présents (`FeedMessage.header.timestamp` = 3 ; `entity` = 2 ; `entity.vehicle` = 4) :

| `VehiclePosition` | Contenu |
|---|---|
| 1 `trip` | 1 `trip_id` (même format que le GTFS statique), 5 `route_id` (ex. « 70 », « 01 »), 6 `direction_id` (0/1) |
| 2 `position` | 1 latitude (float), 2 longitude (float), 3 cap en degrés (float), 4 odomètre, 5 vitesse m/s |
| 3, 4 | rang et statut de l'arrêt courant |
| 5 `timestamp` | secondes Unix de la position (âge médian 20 s, maximum observé 48 min) |
| 7 `stop_id` | arrêt courant |
| 8 `vehicle` | 1 id (`ineo-bus:79140`), 2 libellé (destination en majuscules) |

- Échantillon pour les tests : `specs/exemples/vehicle-positions.pb` (extrait réel réduit).
- Rapprochement avec S1 : `route_id` « 01 » ↔ `bordeaux:Line:01:LOC` ; `direction_id` 0/1 ↔ DirectionRef « 0 »/« 1 ».
- Lecture par un décodeur protobuf minimal écrit dans le projet : aucune nouvelle dépendance. Champ inconnu ignoré.

## 2. Où les bus apparaissent

- **Fiche d'arrêt** : les bus du couple ligne + sens sélectionné (celui dont le tracé est dessiné), à tous les crans où la carte est visible.
- **Carte d'un trajet** : pour chaque étape de l'itinéraire affiché, les bus de sa ligne dans son sens.
- **Carte d'exploration sans sélection**, mode « choisir sur la carte », détail d'une course : aucun bus.

## 3. Règles

- Position de plus de 3 minutes (horloge injectable) : le bus n'est pas affiché.
- Actualisation toutes les 20 s, seulement si des bus sont à afficher, que l'écran est au premier plan et la carte visible (fiche au cran plein écran : pas d'appel). Arrêt immédiat sinon. Jamais en arrière-plan.
- Un seul téléchargement partagé, cache de 15 s en mémoire ; rien dans Room.
- Échec ou réponse invalide : les positions précédentes restent (et expirent à 3 min) ; l'annulation n'est jamais avalée.

## 4. Présentation

- Marqueur à la couleur de la ligne, bord contrasté, flèche orientée selon le cap ; distinct des pastilles d'arrêt ; dessiné au-dessus du tracé.
- Toucher un marqueur : bulle « <ligne> → <destination> · il y a N s ». La destination vient du libellé du sens déjà connu de l'application, pas du libellé en majuscules du flux.
- Texte dans la fiche et la feuille du trajet (alternative TalkBack à la carte) : « N bus en circulation » (singulier/pluriel), « Aucun bus localisé », « Positions des bus indisponibles » (dernier appel en échec, et aucune donnée ou dernière lecture réussie de plus de 3 minutes).

## 5. Hors périmètre

Animation entre deux positions, suivi d'un bus par la caméra, « à N arrêts de vous », positions sur le widget, « Voir sur la carte » depuis une perturbation.
