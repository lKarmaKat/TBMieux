# 04 — Données : API open data TBM (SIRI-Lite)

Toutes les constatations ci-dessous viennent de **requêtes réelles faites le 2026-12-15** (échantillons réduits dans [`exemples/`](exemples/)). Ce qui n'a pas pu être vérifié est listé explicitement comme **à valider**.

## Source

- Jeu de données « Réseau urbain et scolaire TBM » sur transport.data.gouv.fr (formats GTFS, NeTEx, SIRI Lite, GTFS-RT).
- Documentation officielle : « Documentation Bordeaux KB2M SIRI-lite.pdf » (jointe au jeu de données).
- **À valider avant toute publication** : licence exacte du jeu de données et obligations d'attribution.

## Accès

- Base : `https://bdx.mecatran.com/utw/ws/siri/2.0/bordeaux/<méthode>.json`
- Authentification : paramètre `AccountKey`. La documentation indique que la clé `opendata-bordeaux-metropole-flux-gtfs-rt` est celle de l'open data : elle est **publique**, aucun secret à protéger, aucune inscription.
- En-tête recommandé : `Accept: application/json`.
- Limites de débit : **non documentées dans ce qui a été consulté — à valider**. Hypothèse prudente : peu de requêtes, pas d'actualisation en boucle, une requête par arrêt distinct.

## Méthodes utilisées

| Méthode | Usage dans TBMieux | Taille constatée |
|---|---|---|
| `lines-discovery` | Liste des lignes + libellés de directions | ~52 Ko, 202 lignes |
| `stoppoints-discovery` | Liste des arrêts physiques, zones, lignes desservies, coordonnées | ~1,4 Mo, 5 239 arrêts physiques / ~2 170 zones (voir ci-dessous) |
| `stop-monitoring` | Prochains passages à un arrêt (`MonitoringRef`, `LineRef` optionnel) | ~7 Ko pour un arrêt de la ligne 1 (11 passages) |
| `general-message` | Perturbations et informations | ~70 Ko, 77 messages |

Méthodes disponibles non utilisées en v1 : `estimated-timetable`, `check-status`, positions de véhicules (GTFS-RT).

## Structure et champs utiles

### `lines-discovery`

`Siri.LinesDelivery.AnnotatedLineRef[]` :

- `LineRef.value` — ex. `bordeaux:Line:01:LOC` (identifiant stable à stocker).
- `LineCode.value` — code affiché (ex. `1`).
- `LineName[0].value` — nom (ex. `Lianes 1`).
- `Destinations[]` — `{ DirectionRef.value: "0"|"1", PlaceName[0].value: "MERIGNAC BEAUDESERT" }`.

**Piège constaté :** sur 202 lignes, **74 n'ont aucune destination** et 11 n'en ont qu'une. On ne peut donc pas s'appuyer uniquement sur ce champ pour libeller les directions (voir « Libellé de direction » plus bas).

### `stoppoints-discovery`

`Siri.StopPointsDelivery.AnnotatedStopPointRef[]` :

- `StopPointRef.value` — arrêt physique, ex. `bordeaux:StopPoint:BP:279:LOC` (**c'est la valeur à passer en `MonitoringRef`**).
- `StopAreaRef.value` — zone regroupant les arrêts du même nom (sert à la recherche par nom).
- `StopName.value` — nom affiché.
- `Lines[].value` — lignes desservant cet arrêt physique.
- `Location.latitude/longitude` — coordonnées (utiles pour la carte en v2).

**Pièges constatés à l'implémentation (S1) :** 1 313 arrêts sur 5 239 n'ont pas de `StopAreaRef` (1 299 d'entre eux n'ont aucune ligne et ne sont pas cherchables). Les 14 arrêts sans zone mais avec des lignes sont rattachés à la zone de même nom si elle est unique, sinon à une zone synthétique `tbmieux:area:<nom normalisé>` (6 créées). Au total : 2 164 zones réelles + 6 synthétiques = 2 170. 322 noms de zone sont partagés par plusieurs zones (ex. « Quinconces » : 4) : l'écran de recherche (S2) doit regrouper les homonymes ou afficher les lignes desservies.

### `stop-monitoring`

`Siri.ServiceDelivery.StopMonitoringDelivery[0].MonitoredStopVisit[]` ; par visite, sous `MonitoredVehicleJourney` :

- `LineRef.value`, `DirectionRef.value` (`"0"`/`"1"`), `DirectionName[0].value`, `DestinationName[0].value`.
- `FramedVehicleJourneyRef.DatedVehicleJourneyRef` — identifiant de course (utile pour dédoublonner).
- `MonitoredCall` : `ExpectedArrivalTime`/`ExpectedDepartureTime` (temps réel), `AimedArrivalTime`/`AimedDepartureTime` (théorique), `Order` (rang de l'arrêt dans la course).

Comportement constaté : la requête avec seulement `MonitoringRef` renvoie les passages de **toutes les lignes et directions** de l'arrêt ; la documentation indique un paramètre `LineRef` optionnel pour filtrer. Le filtre par **direction** se fait côté client sur `DirectionRef`.

Exemple observé : heure prévue `12:05:46Z` pour une heure théorique `12:06:36Z` → véhicule **en avance de 50 s** ; l'écart peut donc être négatif.

### `general-message`

`Siri.ServiceDelivery.GeneralMessageDelivery[0].GeneralMessage[]` :

- `InfoMessageIdentifier.value`, `InfoMessageVersion`.
- `InfoChannelRef.value` — `Perturbation` (67) ou `Information` (10) à la date d'observation.
- `ValidUntilTime` — fin de validité (**pas de date de début** constatée).
- `Content.LineRef[]` — lignes concernées ; `Content.StopPointRef[]` — arrêts concernés.
- `Content.Message[]` — deux entrées : `shortMessage` et `longMessage`.

**Piège constaté (S4) :** la réponse réelle de `general-message` porte `Status: false` **alors qu'elle contient 77 messages valides** : ce champ ne signifie pas « erreur » pour cette méthode (contrairement à `stop-monitoring`, qui renvoie `Status: true` même sans passage, vérifié sur 14 arrêts). Règles retenues : `ErrorCondition` = erreur ; `Status:false` avec messages = valide ; `Status:false` sans aucun message = suspect, refusé une fois (cache conservé) puis accepté à la 2e réponse vide consécutive. Les textes sont du texte brut (retours à la ligne, tabulations, espaces insécables ; aucun HTML ni URL observés ; long message jusqu'à ~1 800 caractères). Un même message peut viser jusqu'à 63 lignes ; les messages sans `LineRef` sont ignorés.

**Constat :** les 77 messages sont rattachés à des **lignes** ; **aucun n'est rattaché à un arrêt** (`StopPointRef` toujours vide). Voir la règle d'affichage dans 02-fonctionnel.md.

## Règles de traitement

### Temps

- Les horodatages sont en UTC (suffixe `Z`) ; conversion en `Europe/Paris` à l'affichage uniquement ; stockage en instants (`Instant`).
- Ne se fier qu'à l'horloge de l'appareil pour « maintenant » ; l'`ResponseTimestamp` sert à afficher l'âge de la donnée.

### Libellé de direction

Ordre de résolution :
1. `DirectionName` d'une visite de `stop-monitoring` correspondant à la ligne et à la direction (source la plus fiable, disponible dès qu'un passage est prévu) ;
2. à défaut, `Destinations` de `lines-discovery` pour le `DirectionRef` ;
3. à défaut, libellé générique « Aller » (direction 0) / « Retour » (direction 1), lu « sens aller, destination inconnue » par TalkBack.

Le libellé trouvé à la création du favori est **mis en cache** dans le favori. *(Cohérence 0/1 entre `lines-discovery` et `stop-monitoring` vérifiée sur la ligne 1 ; à vérifier sur d'autres lignes.)*

### Mutualisation des requêtes

Une actualisation regroupe les favoris par `StopPointRef` : **une requête `stop-monitoring` par arrêt physique distinct**, puis répartition des visites par `LineRef`/`DirectionRef`.

### Cache des référentiels

- `lines-discovery` et `stoppoints-discovery` sont téléchargés au premier lancement puis rafraîchis au plus une fois par semaine (ou sur demande dans les réglages).
- Parsing de `stoppoints-discovery` en flux (≈1,4 Mo) et insertion en transaction ; ne jamais le faire sur le thread principal.
- Les identifiants (`LineRef`, `StopPointRef`) peuvent changer lors d'une refonte du réseau : un favori dont l'arrêt ou la ligne n'existe plus est marqué « obsolète » (voir 02-fonctionnel.md).

### Réseau

- HTTPS uniquement ; délai d'attente 10 s ; une seule nouvelle tentative avec attente courte ; `User-Agent` identifiant l'application (`TBMieux/<version>`).
- Ne jamais bloquer l'interface ; toute erreur réseau dégrade vers « dernière donnée connue ».

## À valider (non encore vérifié)

1. Limites de débit / quotas de l'API.
2. Comportement quand `ExpectedArrivalTime` est absent (course non suivie en temps réel).
3. Présence de couleurs/types de lignes (tram, bus, bateau) : absents des réponses SIRI observées ; probablement dans le GTFS statique (`routes.txt`) — à vérifier si on veut des pastilles colorées.
4. Prise en charge côté serveur du filtre `DirectionRef` dans `stop-monitoring`.
5. Stabilité des identifiants dans le temps.
