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

Le widget utilise des tailles réactives (`SizeMode.Responsive`) ; le contenu s'adapte à la taille choisie par l'utilisateur.

| Format | Taille indicative | Contenu par favori |
|---|---|---|
| Compact | 2×1 | 1 favori : pastille ligne, arrêt, **prochain passage** |
| Moyen | 3×2 ou 4×2 | 2 à 3 favoris : pastille, arrêt, direction, **2 prochains passages** |
| Grand | 4×3 ou plus | jusqu'à ~6 favoris, mêmes infos ; défilement si plus de favoris que de place |

Éléments communs à tous les formats :

- **Bouton de rafraîchissement** (icône) ; pendant l'actualisation, indicateur de chargement.
- **Heure de dernière mise à jour** discrète (« màj 12:04 »), absente en format compact si la place manque.
- **Indicateur de perturbation** (icône d'avertissement) sur chaque favori dont la ligne a un message actif ; un appui ouvre l'écran E3 du favori dans l'application.
- Un appui sur le corps du widget ouvre l'application (E1) ou le détail du favori (E3) selon la zone touchée.

Les nombres de favoris par format ci-dessus sont des **objectifs de conception** ; ils seront ajustés sur appareil réel.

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
