# Spécifications TBMieux

Version du document : 0.1 (brouillon) — 2026-12-15

| Fichier | Contenu |
|---|---|
| [01-vision-perimetre.md](01-vision-perimetre.md) | Objectif, utilisateur cible, périmètre, hors-périmètre |
| [02-fonctionnel.md](02-fonctionnel.md) | Écrans et comportements de l'application |
| [03-widgets.md](03-widgets.md) | Widgets : tailles, configuration, rafraîchissement |
| [04-donnees-api-tbm.md](04-donnees-api-tbm.md) | API open data TBM (SIRI-Lite) : endpoints, champs, pièges constatés |
| [05-architecture.md](05-architecture.md) | Pile technique, modules, stockage, qualité |
| [06-plan-versions.md](06-plan-versions.md) | Index des tranches et état d'avancement |
| [tranches/](tranches/) | Une fiche par tranche : périmètre, critère d'acceptation, détail livré, constats |
| [13-affichage-tbm.md](13-affichage-tbm.md) | Écarts d'affichage des arrêts bus et tram avec l'appli TBM (à valider) |
| [07-publication-et-questions-ouvertes.md](07-publication-et-questions-ouvertes.md) | Précautions pour une publication future, points à trancher |
| [exemples/](exemples/) | Réponses **réelles** de l'API (réduites), servant de jeux de test |

## Décisions déjà prises (avec le propriétaire du projet)

- Nom de l'application : **TBMieux** (dépôt : `TBMeilleur`).
- Un favori = **arrêt + ligne + direction**.
- Plusieurs favoris par widget, choisis à la pose du widget ; un petit widget par favori **ou** un grand widget pour plusieurs favoris.
- Rafraîchissement limité par Android + **bouton de rafraîchissement**.
- Perturbations affichées **dans le widget et dans l'application**.
- Cible : **Android 15**, widgets modernes (Jetpack Glance).
- v1 **sans carte** (sélection ligne → direction → arrêt, ou recherche par nom) ; carte en v2.
- Usage personnel d'abord ; publication éventuelle plus tard (voir fichier 07).
- Hors périmètre : itinéraires, titres de transport. Les positions des bus en temps réel, d'abord exclues, sont traitées par `12-position-des-bus.md` (C5).
- Organisation du dépôt : `specs/` (spécifications) et `app/` (code de l'application).
- Méthode : un agent implémente (Sonnet 5.5, effort low), un autre relit (Sonnet 5.5, effort medium, high si risqué) ; Opus uniquement en cas de problème (voir 06).
