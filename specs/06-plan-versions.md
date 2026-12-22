# 06 — Plan de réalisation par tranches (index)

Chaque tranche est **verticale** : elle livre quelque chose d'utilisable de bout en bout, compile en CI et produit un APK installable. On n'attaque la tranche suivante que lorsque la précédente est validée.

Ce fichier ne contient plus que l'état des tranches. Le périmètre, le critère d'acceptation, le détail livré et les constats de chaque tranche sont dans **`specs/tranches/`**, une fiche par tranche. Un agent qui traite une tranche ne lit que la fiche de cette tranche.

| Tranche | Contenu | État (d'après ce plan) | Fiche |
|---|---|---|---|
| S0 | Socle : projet Gradle, CI, APK debug | non renseigné | [S0](tranches/S0.md) |
| S1 | Données : API, Room, référentiels | non renseigné | [S1](tranches/S1.md) |
| S2 | Favoris sans passages | non renseigné | [S2](tranches/S2.md) |
| S3 | Prochains passages dans l'application | non renseigné | [S3](tranches/S3.md) |
| S4 | Perturbations | non renseigné | [S4](tranches/S4.md) |
| S5 | Premier widget compact et rafraîchissement | non renseigné | [S5](tranches/S5.md) |
| S6 | Widgets moyen et grand, règles d'ancienneté | révisée en 0.19.x | [S6](tranches/S6.md) |
| S7 | Compléments | faite, v0.7.0 | [S7](tranches/S7.md) |
| S8 | Durcissement | faite en grande partie | [S8](tranches/S8.md) |
| S9 | Trajets (découpée en S9a et S9b) | découpée | [S9](tranches/S9.md) |
| S9a | Trajets : édition | faite, v0.9.0 | [S9a](tranches/S9a.md) |
| S9b | Trajets : données, calcul, détail, widget | faite, v0.10.0 | [S9b](tranches/S9b.md) |
| S10 | Choix de la ligne en grille | faite, v0.16.0 | [S10](tranches/S10.md) |
| C1 | Carte : socle | fait, v0.11.0 | [C1](tranches/C1.md) |
| C2 | Carte : fiche complète | fait, v0.12.0 | [C2](tranches/C2.md) |
| C3 | Carte : position et « + Trajet » | fait, v0.13.0 | [C3](tranches/C3.md) |
| C4 | Carte : carte des trajets | fait, v0.14.0 | [C4](tranches/C4.md) |
| C5 | Carte : localisation des bus | fait, v0.21.0 ; à valider sur appareil (voir fiche) | [C5](tranches/C5.md) |
| C6 | Carte : volet à trois crans | fait, v0.17.0 | [C6](tranches/C6.md) |
| C7 | Carte : volet « Proches » par arrêt, avec passages | fait, v0.20.0 (T1 à T8, corrections, rayon 300 m) ; à valider sur appareil (voir fiche) | [C7](tranches/C7.md) |
| C8 | Carte : onglet « Dans la zone » | fait, en attente de fusion ; à valider sur appareil (voir fiche) | [C8](tranches/C8.md) |
| C9 | Carte : corrections de la fiche (sens et quai, heures, toucher) | fait, v0.21.0 ; essayé sur émulateur, à valider sur appareil (voir fiche) | [C9](tranches/C9.md) |
| C10 | Carte, pastilles et couleurs façon TBM | fait, v0.21.0 ; essayé sur émulateur (sauf le retrait des bulles), à valider sur appareil | [C10](tranches/C10.md) |
| C11 | Page d'arrêt façon TBM | fait, v0.21.0 ; essayé sur émulateur, à valider sur appareil | [C11](tranches/C11.md) |
| — | Transverses : listes de contrôle, décisions, captures, mode démo | — | [transverses](tranches/transverses.md) |
| — | Correctifs par version (v0.14.1 à v0.18.0) | — | [correctifs](tranches/correctifs.md) |

La méthode de travail (rôles, escalade vers Opus, garde-fous) est dans `specs/workflow.md`.
