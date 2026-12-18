# Transverses : listes de contrôle, décisions, captures, mode démo

Sujets qui ne concernent pas une seule tranche. Contenu repris tel quel de `specs/06-plan-versions.md` et de `app/README.md` lors du découpage du 18/12/2026. Quand une information figure dans les deux sources, les deux versions sont conservées, à fusionner plus tard.

## Liste de contrôle manuelle des widgets (à chaque tranche S5–S8)

1. Poser un widget → l'écran de configuration s'ouvre ; annuler ne laisse pas de widget.
2. Choisir 2 favoris → ordre respecté.
3. Bouton de rafraîchissement → heure de mise à jour change.
4. Mode avion → dernières données + âge, aucun crash.
5. Redémarrage du téléphone → widget conservé.
6. Supprimer un favori utilisé par un widget → le widget se met à jour sans erreur.
7. Redimensionner → le contenu s'adapte.
8. Thème sombre / clair.


## Décisions de KarmaKat du 15/12/2026 (à implémenter plus tard)

- **Couleurs** : garder les couleurs officielles des lignes TBM (bus et tram), adaptées aux thèmes clair et sombre (contraste) — S8.
- **Pas de notifications** de perturbation.
- **Rafraîchissement au déverrouillage** du téléphone : oui (à valider sur HyperOS).
- **Favoris par plage horaire** (matin/soir) : voir S9 « Trajets ».
- **Passage sans heure estimée** : affichage « icône + heure » : icône « pas de suivi » avec l'horaire théorique en petit (remplace le `~HH:mm` actuel) — S8, non fait en S7.
- Le nom reste TBMieux.


## Captures d'écran et comparaison aux maquettes (17/12/2026)

KarmaKat constate que les maquettes ne sont pas toujours respectées. Mise en place (détails et commandes : `specs/captures/README.md`) :

- **Captures** (Roborazzi) des tests Robolectric : écrans de la carte (arrêts proches, fiche mi-hauteur, fiche plein écran) et widgets compacts (étroit, large, alerte), en clair et sombre. Références versionnées dans `specs/captures/reference/` ; `verifyRoborazziDebug` échoue en cas de dérive. **Une modification volontaire de l'interface régénère les références dans le même commit** (`recordRoborazziDebug`), et le changement des PNG est relu comme du code.
- **Maquettes** HTML de `specs/` rendues en PNG (`scripts/captures/render-mockups.js`), et **comparaison côte à côte** (`scripts/captures/compare.py`) dans `specs/captures/comparaison/`.
- **Workflow de relecture** : pour chaque écran touché par une tranche, l'agent de relecture régénère les captures et la comparaison, joint (cite) l'image `comparaison/<écran>-<thème>.png`, nomme la maquette ou la spec de référence (`MAPPING` du script ; à compléter quand un nouvel écran est capturé) et liste chaque écart visible (textes, ordre, couleurs, espacements, éléments manquants). Un écran sans maquette est jugé sur la spec écrite, et on l'écrit dans la relecture. L'agent d'implémentation ajoute le test de capture de tout nouvel écran.
- **Non couvert** : widgets moyen et grand (liste), tuiles de carte et tracés, couleurs dynamiques du Redmi, TalkBack : à juger sur le téléphone.
- **Constats à la mise en place** : la maquette « fiche » de la carte (`fiche-*-1-fiche-mi-hauteur.png`) montre un en-tête de ligne centré (pastille « 34 », « Favori » / « + Trajet »), un bandeau « Arrêt accessible » et une carte avec tracé ; l'écran réel capturé à mi-hauteur a un volet plus bas, une liste de sens avec étoiles et « Tous les horaires » en lien. La comparaison est dans `specs/captures/comparaison/carte-2-fiche-mi-hauteur-*.png` : à trancher avec KarmaKat (maquette ou écran réel à mettre à jour). Widget compact étroit (110 dp) : le nom de l'arrêt est tronqué (« M… ») et les minutes réduites à « … » dans la capture : à confirmer sur le Redmi.

### Mise en conformité de la fiche d'arrêt avec la maquette (17/12/2026)

Demande de KarmaKat : l'existant doit correspondre aux maquettes. Fiche mi-hauteur alignée sur `parcours-*-3-fiche-sens` : titre plus grand et sous-titre « Choisissez le sens à suivre », lignes de sens avec grande pastille, « → sens » en gras, passages séparés par « · », sens sélectionné en carte arrondie, pastilles « + Trajet » (ton plein, arrondie) et « ♿ Arrêt accessible » sous la liste (l'accessibilité n'est plus un sous-titre). Plein écran (`fiche-*-2`) : nom de l'arrêt plus grand, en-tête resserré. Références de capture régénérées.

**Écarts restants** (voir `specs/captures/comparaison/carte-2-*` et `carte-3-*`) : boutons Actualiser et Fermer dans le titre du volet (absents de la maquette, nécessaires : la maquette ferme par la flèche ← sur la carte) ; volet pleine largeur, pas en carte flottante aux coins arrondis avec marge ; « Réduire la liste des sens » et « Tous les horaires » restent des boutons texte (absents de la maquette 3) ; la maquette `fiche-1` (en-tête centré, un seul sens sélectionné) n'a pas d'équivalent : c'est l'état « un sens choisi » de la même fiche, à traiter si KarmaKat veut ce rendu ; carte (tracé, bulle, flèche ←, bandeau « Arrêt accessible » sur la carte) non capturée ; libellé « + Trajet » (maquette 3 : « + Ajouter à un trajet »).

**Fiche à un sens (17/12/2026, demande « Applique »)** : quand un seul sens est affiché (`expanded = false`), l'en-tête est centré comme `fiche-*-1-fiche-mi-hauteur` : grande pastille, arrêt, « → sens ▾ (2 sens, 1 autre ligne) » (le ▾ rouvre la liste de tous les sens), pastilles « ☆/★ Favori » et « + Trajet », carte des prochains passages, pastille « Arrêt accessible », « Tous les horaires ». Capture `carte-4-fiche-un-sens`. Écarts : Actualiser et Fermer en haut à droite ; la carte des passages n'affiche pas « Dernier passage 23:12 · prochain 05:48 » ni l'icône horloge (donnée non disponible) ; « Tous les horaires » n'est pas inclus dans la fiche mi-hauteur (cran plein écran) ; bandeau « Arrêt accessible » sur la carte non fait (pastille dans la fiche).



## Mode démo hors ligne (v0.18.1, 17/12)

Demande de KarmaKat : pouvoir builder et voir le rendu sans appeler l'API TBM. Livré (build debug uniquement) : `DemoApiInterceptor` sert les réponses de `specs/exemples` (horodatages décalés sur « maintenant », arrêt demandé substitué à l'arrêt 279 de l'exemple), le GTFS statique est refusé (repli sur l'extrait embarqué), arrêts de démo dans `app/src/debug/assets/demo/` (Manège, Blancherie, ligne 1). Interrupteur dans Réglages (section visible seulement en debug) ; il relance la mise à jour des référentiels. Le release ne contient ni les exemples ni l'interrupteur. Guide Android Studio dans `app/README.md`. Limite : les tuiles de carte ne sont pas simulées.
