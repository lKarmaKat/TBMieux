# 03 — Widgets

Technologie : **Jetpack Glance** (widgets Android modernes, Android 15).

## Modèle

- Un widget affiche **1 à N favoris**. Le nombre de favoris visibles dépend de la taille du widget.
- **Chaque widget posé est indépendant** : son propre ensemble de favoris, mémorisé par identifiant de widget (`appWidgetId`).
- Android ne permet pas à une application de poser des widgets automatiquement. Deux chemins sont donc offerts :
  1. Pose classique depuis le sélecteur de widgets du lanceur.
  2. Bouton **« Ajouter un widget »** dans l'application (écran de validation d'un favori, E3), qui demande à Android d'épingler un widget ; l'utilisateur confirme dans la boîte de dialogue système.

## Configuration à la pose

À la pose (ou via « reconfigurer » par appui long), une activité de configuration s'ouvre :

- Liste des favoris avec cases à cocher ; ordre d'affichage modifiable.
- Pré-sélection : le favori d'où vient l'action « Ajouter un widget », sinon aucun.
- Limite : autant de favoris que le plus grand format le permet (voir ci-dessous) ; au-delà, message explicatif.
- Si l'utilisateur n'a aucun favori : redirection vers l'ajout de favori puis retour à la configuration.
- Annuler = le widget n'est pas posé.

## Formats (adaptatifs)

Le widget utilise des tailles réactives (`SizeMode.Exact` : la taille réelle donnée par le lanceur) ; le contenu s'adapte à la taille choisie par l'utilisateur. Maquette de référence : `specs/widgets/maquette-widgets.html` (validée par KarmaKat, proportions à jour).

| Format | Taille indicative | Contenu |
|---|---|---|
| Compact | 2×1 | **1 favori** (le premier). Mêmes tailles de texte que le moyen, sans agrandissement avec la hauteur ; le contenu est centré verticalement dans le widget. Mêmes passages que le moyen pour ce favori, dans la limite de la largeur. |
| Moyen | 3×3 (taille de pose par défaut ; en 3×2 : deux favoris) | **Autant de favoris que la hauteur le permet** (au moins 3 sur un widget de la hauteur posée par défaut), liste qui défile au-delà. |
| Grand | 4×3 et plus | Même présentation que le moyen, avec plus de place ; défilement au-delà. |

### Construction d'un favori (compact, moyen, grand : identique)

- **Pas d'en-tête** : ni titre « TBMieux », ni ligne « màj » en tête.
- **Ligne du haut** : « arrêt ➜ direction » (arrêt en gras), sur toute la largeur jusqu'au bouton d'actualisation ; la direction se tronque par « … » si elle ne tient pas.
- **Ligne du bas** : la pastille de ligne (en dessous de la ligne du haut, pas à côté), puis les passages : le premier en gros, les suivants plus petits, séparés par « · », **jusqu'à trois**. L'unité « min » n'est écrite qu'une fois, après le dernier passage en minutes (« 1 · 8 min · 23:30 »). Les passages suivants le premier ne s'affichent que si la largeur le permet (compact étroit : un seul). Tailles des passages : **premier passage 20 sp, passages suivants 15 sp, unité « min » 12 sp** ; identiques dans le compact, le moyen et le grand.
- **Pastille** : le **point rouge** de perturbation sur son coin haut droit est conservé. Les icônes de passage sont conservées : horloge rouge (retard), icône « proche » (fournie par KarmaKat), onde barrée (horaire théorique, pas de suivi). Icône « information » après les passages si le favori a une information.
- **Bouton d'actualisation** : au bout de la ligne du haut. Compact : celle du favori affiché. Moyen et grand : celle du **premier** favori seulement ; sa zone tactile occupe toute la hauteur de la ligne (≥ 44 dp de large).
- **Appui** sur un favori : ouvre son détail (E3). Une seule cible TalkBack par favori (description complète).

### Ancienneté des données (règles d'affichage)

1. Donnée de moins de 5 min : minutes (« 4 min »), aucune mention « màj ».
2. De 5 à 15 min : heures de passage figées (heure prévue en temps réel si elle existe, sinon théorique), avec « màj 12:54 » en petit **sur ce favori**.
3. Plus de 15 min : mêmes heures, grisées, avec « màj ».
4. Aucun passage exploitable (donnée fraîche ou ancienne) : message **« Aucun passage prévu »** ; grisé avec « màj » si la donnée a plus de 5 min. Le message « Données anciennes » n'existe plus dans les widgets.
5. Arrêt jamais chargé : « Non chargé ». Échec de l'actualisation demandée : le message d'échec est affiché en petit, en rouge, en bas du widget (les dernières données restent affichées).

### Défilement (moyen et grand)

- Le nombre de favoris visibles se déduit de la hauteur réelle du widget (une ligne de favori ≈ 52 dp). Au-delà, la liste défile verticalement.
- S'il y a plus de favoris que de place, **aucun repère** n'est affiché : la dernière ligne visible est coupée, ce qui signale la suite, et la liste défile. (Si la hauteur est un multiple exact de 52 dp, rien n'est coupé : il n'y a alors pas de signal de défilement.) (Le repère « + N autres favoris » est supprimé ; le widget ne connaît pas la position de défilement, donc il ne peut pas le masquer en bas de liste.)
- Limite connue : le défilement réel d'une liste de widget ne se teste que sur le téléphone (voir Points restants).

### Éléments communs

- **Bouton pendant une actualisation** : plus d'indicateur tournant. Tant qu'une actualisation demandée est signalée en cours (au plus 20 s, voir `REFRESH_INDICATOR_TIMEOUT`), la flèche est **fixe** et teintée `outline` (au lieu de la teinte normale `onSurfaceVariant`). Elle redevient normale dès que l'actualisation se termine, ou au plus tard 20 s après son lancement.
- **Appui pendant une actualisation en cours** : aucune nouvelle requête ; l'activité relais affiche un **toast** « Actualisation déjà en cours » (texte dans `strings.xml`) puis se ferme. Un appui hors de cette période lance l'actualisation normalement (plafonds habituels, voir `WidgetRefresher`).
- Limite assumée : la flèche ne reste pas grisée 20 s **après** la fin d'une actualisation (cela exigerait un redessin programmé, peu fiable sur HyperOS). Une actualisation qui se termine en moins de 20 s rend la flèche normale aussitôt.
- **Indicateur de perturbation** : le point rouge sur la pastille (voir ci-dessus) ; un appui ouvre E3 du favori.
- Pas de favori : « Aucun favori — touchez pour configurer » (compact, à toute taille).
- La **rapidité** du bouton d'actualisation reste **hors périmètre** (à traiter à part). Le retour visuel décrit ci-dessus (flèche grisée, toast) est dans le périmètre.

## Problème du temps qui passe entre deux rafraîchissements

Un widget n'est pas « vivant » : « dans 4 min » calculé à 12:04 est faux à 12:09. Règle retenue :

1. Au rafraîchissement, on stocke les **heures de passage prévues** (pas seulement les minutes).
2. Affichage tant que la donnée a **moins de 5 minutes** : minutes restantes (« 4 min »).
3. Au-delà de 5 minutes sans actualisation : bascule automatique sur l'**heure de passage** (« 12:08 ») avec la mention « màj 12:04 », pour ne jamais afficher un compte à rebours périmé.
4. Au-delà de 15 minutes : affichage grisé.

## Rafraîchissement

- **Automatique** : `WorkManager`, tâche périodique ; Android impose un minimum d'environ **15 minutes** en arrière-plan et peut différer l'exécution (économie d'énergie, mode Doze). Ce n'est pas une garantie temps réel.
- **Manuel** : le bouton du widget déclenche une actualisation immédiate (tâche unique prioritaire). C'est le moyen fiable d'obtenir des données fraîches.
- **À l'ouverture de l'application** : actualisation de tous les favoris.
- *À étudier en v1.1* : actualisation à l'allumage de l'écran / au déverrouillage, si Android 15 le permet proprement sans surconsommer. Non garanti, à valider sur appareil.
- Mutualisation : tous les widgets et l'application partagent le même cache. Une actualisation fait **au plus une requête par arrêt physique distinct** parmi les favoris concernés, quel que soit le nombre de widgets.
- Pas de rafraîchissement en boucle : une actualisation par déclenchement, avec délai d'attente de 10 s et une seule nouvelle tentative.
- Si aucun widget n'est posé, la tâche périodique n'est pas planifiée.

## Particularité Xiaomi / HyperOS (Redmi Note 13)

Les surcouches Xiaomi (MIUI/HyperOS) **tuent agressivement les tâches d'arrière-plan** : sans réglage, le rafraîchissement automatique peut ne jamais s'exécuter. L'application doit :
- détecter l'absence d'exemption d'optimisation de batterie et expliquer à l'utilisateur, dans les réglages (E5), comment l'accorder (« Économie de batterie : Aucune restriction », « Démarrage automatique : activé », application verrouillée dans les applications récentes) ;
- ne jamais compter sur le rafraîchissement automatique seul : le **bouton du widget et l'ouverture de l'application restent les chemins fiables**.

## Cycle de vie

- Suppression d'un widget → suppression de sa configuration.
- Suppression d'un favori → il disparaît des widgets qui le contenaient ; un widget devenu vide affiche « Aucun favori — touchez pour configurer ».
- Redémarrage du téléphone → les widgets reprennent leur dernier état stocké puis sont actualisés.
- Mise à jour de l'application → les configurations de widgets sont conservées (schéma de stockage versionné).

## Accessibilité

- Description vocale complète par favori (voir 02-fonctionnel.md).
- Cibles tactiles ≥ 48 dp pour le bouton de rafraîchissement.
- Contraste conforme en thèmes clair et sombre ; couleurs dynamiques si disponibles.
