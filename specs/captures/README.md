# Captures et comparaison aux maquettes

| Dossier | Contenu | Produit par |
|---|---|---|
| `reference/` | Rendu réel (Compose, Glance) de chaque écran capturé, clair et sombre. **Versionné** : c'est la référence. | `./gradlew recordRoborazziDebug` |
| `maquettes/` | Maquettes HTML de `specs/` rendues en PNG (Chromium sans écran). | `node scripts/captures/render-mockups.js` |
| `comparaison/` | Capture (gauche) et maquette (droite) côte à côte, pour la relecture. | `python3 scripts/captures/compare.py` |

Commandes (depuis `app/`, avec `ANDROID_HOME`) :

- Régénérer les références : `./gradlew recordRoborazziDebug --tests '*Screenshots*'`
- Échouer si un écran a dérivé : `./gradlew verifyRoborazziDebug --tests '*Screenshots*'` (sans cette tâche, `testDebugUnitTest` exécute les tests de capture sans rien comparer ni écrire).
- Rendre les maquettes : `NODE_PATH=$(npm root -g) node scripts/captures/render-mockups.js` (Chromium préinstallé du bac à sable ; sinon `CHROMIUM=/chemin/chrome`).
- Comparer : `python3 scripts/captures/compare.py` (Pillow). La table capture → maquette est `MAPPING` dans le script, et `ScreenshotSupport.MOCKUPS` dans les tests.

Les tests sont dans `app/app/src/test/java/dev/karmakat/tbmieux/screenshots/` (Roborazzi, Robolectric en mode graphique NATIVE, téléphone 411×891 dp, 3×). Fond de carte : aplat (`BlankMapSurface`), MapLibre ne tourne pas sous Robolectric.

Limites : les widgets moyen et grand sont capturés via `staticRows = true` (colonne des mêmes lignes à la place du `LazyColumn`, dont le service d'adaptateur ne tourne pas sous Robolectric) : le défilement n'est donc pas testé ; le fond du widget est un aplat, pas un vrai papier peint ; la carte réelle (tuiles, tracés) n'est pas rendue ; les couleurs dynamiques (Material You) sont celles par défaut de Robolectric, pas celles du Redmi.

Limites des maquettes : `specs/carte/maquette-volet-arrets.html` n'est pas dans `render-mockups.js` ; les PNG `maquettes/maquette-volet-arrets-proches-*.png` viennent d'un rendu Chrome sans écran recadré à la main (non reproductible par la commande documentée ; Playwright absent). La maquette plein écran n'existe pas : `carte-6` est comparée à la même maquette que `carte-5`.

Remarque : les noms de fichiers de `reference/applitbm/` (captures de l'application officielle) contiennent des espaces et une apostrophe ; ils n'ont pas été renommés (guillemets nécessaires en ligne de commande).
