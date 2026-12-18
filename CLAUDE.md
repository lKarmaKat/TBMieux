# TBMieux

## Règle de collaboration

Ne rien modifier sans accord préalable. Une demande, une question ou une reformulation reçoit une **réponse**, pas une modification de fichier. Je propose ce que je compte faire, puis j'attends le feu vert avant d'appliquer.

Exception : quand KarmaKat dit explicitement de partir en autonomie (par exemple « lance la tranche », « tu peux y aller tout seul », « fais comme tu sens »), j'applique sans redemander, dans le périmètre annoncé.

## Documentation : qui lit quoi

- Les fichiers `README.md` sont pour les humains. Un agent ne les lit pas, sauf si la tâche porte sur un README.
- Les fichiers `*.ai.md` sont pour les agents. La carte du code est `app/CODE.ai.md`.
- Le détail d'une tranche est dans `specs/tranches/`. Un agent ne lit que la fiche de la tranche qu'il traite (`specs/tranches/S9b.md` pour S9b), pas les autres.
- L'état d'avancement des tranches est dans `specs/06-plan-versions.md`.

| Tâche | À lire |
|---|---|
| Implémenter la tranche X | `specs/tranches/X.md`, la spec indiquée dans la fiche, `app/CODE.ai.md`, `specs/workflow.md` §3 (étapes 1 et 2), §5, §8 ; §6 si la tranche est visuelle |
| Relire une tranche | `specs/tranches/X.md`, la spec, `app/CODE.ai.md`, `specs/workflow.md` §3 (étape 3), §4, §6, §8 |
| Répondre à une question sur une fonctionnalité | `app/CODE.ai.md` (index des fonctionnalités), puis la fiche de la tranche indiquée |
| Coordonner une tranche | `specs/06-plan-versions.md`, `specs/workflow.md` §1 à §4 et §7 |
| Reprise en local (VS Code) | `specs/workflow.md` §9 |

Le coordinateur recopie dans le prompt de chaque agent les « leçons » du §5 du workflow, pour qu'il n'ait pas à les chercher.
