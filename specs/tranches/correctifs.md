# Correctifs et versions hors tranche

Corrections faites après test sur téléphone, par version. Contenu repris tel quel de `specs/06-plan-versions.md` et de `app/README.md` lors du découpage du 18/12/2026. Quand une information figure dans les deux sources, les deux versions sont conservées, à fusionner plus tard.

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
