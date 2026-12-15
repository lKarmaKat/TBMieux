# 01 — Vision et périmètre

## Problème

L'application TBM officielle permet de consulter les prochains passages après avoir choisi un arrêt sur une carte, de voir les perturbations et de définir des favoris, mais **n'offre pas de widget**. Pour un trajet répétitif (domicile ↔ travail), il faut ouvrir l'application et naviguer à chaque fois.

## Objectif

Voir en **un coup d'œil, sans ouvrir l'application**, les prochains passages des arrêts/lignes/directions que l'on utilise vraiment, et savoir s'il y a une perturbation sur ces lignes.

## Utilisateur cible

Un seul utilisateur : le propriétaire du projet, usager quotidien des transports en commun de la métropole bordelaise, sans véhicule personnel, sous Android 15.

## Principes

1. **Simplicité** : peu d'écrans, aucune fonctionnalité qui n'aide pas à répondre à « dans combien de temps passe mon bus ? ».
2. **Widget d'abord** : l'application sert surtout à définir les favoris et à configurer les widgets.
3. **Hors-ligne gracieux** : sans réseau, on affiche la dernière donnée connue avec son âge, jamais un écran vide.
4. **Aucune donnée personnelle collectée** : pas de compte, pas d'analytique, favoris stockés uniquement sur l'appareil.
5. **Frugalité réseau/batterie** : une requête par arrêt distinct, pas de rafraîchissement en boucle.

## Dans le périmètre (v1)

- Gestion de favoris : ajout, suppression, réordonnancement.
- Consultation des prochains passages d'un favori dans l'application.
- Affichage des perturbations/informations par ligne.
- Widgets Android 15 (Glance) avec choix des favoris affichés par widget.
- Rafraîchissement automatique (contraint par Android) + bouton manuel.

## Dans le périmètre (v2)

- Sélection d'un arrêt sur une carte.

## Hors périmètre

- Calcul d'itinéraires, tarification, billettique, vélos (VCub), parkings-relais.
- Position en temps réel des véhicules sur une carte.
- Notifications push d'alerte (pourra être étudié plus tard).
- Comptes utilisateurs, synchronisation entre appareils.
- Compatibilité avec des versions d'Android antérieures à 15.
