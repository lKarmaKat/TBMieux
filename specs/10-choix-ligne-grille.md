# 10 — Choix de la ligne : grille de pastilles (maquette)

Maquette : `specs/lignes/maquette-grille-lignes.html` (clair/sombre, bottom sheet/plein écran, lignes de l'arrêt/toutes). **Statut : implémenté en v0.16.0 (tranche S10)** ; la maquette reste la référence visuelle. Écarts en fin de document.

## Principe
Remplace la liste de numéros de l'étape de trajet par une grille de pastilles carrées colorées comme sur le site TBM.

## Contenu et ordre
- Sections : **Tram** (pastilles rondes A à F) · **Bus** (carrés ; ordre : G, H1, H2, puis numéros croissants, « 39 Est » juste après 39) · **Bus de nuit** (N1 à N8) · **Autres** (navettes Arena, Stade Atlantique, S1, Flex').
- Tri naturel (2 < 15 < 100) ; lignes sans `route_color` (navettes tram 1xx à 4xx, relais) masquées par défaut.
- Couleur de fond = `route_color` du GTFS (`routes.txt`), texte blanc comme TBM. Même fonction de couleur que les pastilles de l'appli.
- Thème sombre : si le contraste fond/fiche < 3:1 (gris des Directes, bleu des Express, nuits), le fond est éclairci par paliers ; texte noir si le blanc passe sous 2:1.

## Présentation
- **Bottom sheet à 86 %** (recommandé : on garde le contexte de l'étape, geste de fermeture connu), extensible en plein écran. Plein écran possible si 3+ colonnes de sections gênent.
- 5 colonnes, pastilles ≥ 48 dp (≈ 67 dp sur 400 dp), écart 8 dp. Filtre en tête : « Lignes de l'arrêt » (défaut, si l'arrêt est déjà choisi) / « Toutes les lignes » (les autres sont estompées, avertissement sur le bouton si on en choisit une).
- Sélection : anneau accent 4 dp + coche (pas seulement la couleur). Bouton bas « Choisir la ligne 34 », désactivé tant que rien n'est choisi. Fermeture : ✕, toucher le fond, Retour.
- Après choix : la ligne s'affiche en pastille + « Ligne 34 · Bus » + « Changer » ; le sens se choisit ensuite (spec 08).

## Accessibilité
Libellé TalkBack : « Ligne 34, bus, sélectionnée, bouton » (`clearAndSetSemantics`, rôle bouton, état sélectionné). Zone tactile ≥ 48 dp, focus visible, `prefers-reduced-motion` respecté, section = titre (heading).

## Mise en œuvre (v0.16.0)
- Domaine pur et testé (`domain/LineGrid.kt`) : `lineSection`, `isLineListed`, `buildLineGrid`, `defaultLineFilter`. Interface : `ui/trips/LineGridSheet.kt` (feuille modale Material 3, `LazyVerticalGrid` à 5 colonnes) ; champ « Ligne » du formulaire d'étape (`TripEditScreen.kt`) ; couleurs officielles et lignes de l'arrêt lues par `TripEditViewModel` (`GtfsLookup.routeColors`, `StopCatalog.linesServingStop`, référentiel local, aucun réseau).
- Le filtre « Lignes de l'arrêt » est proposé d'office quand l'arrêt de montée est déjà choisi dans l'étape (descente de l'étape précédente, ou arrêt venu de la carte) et qu'au moins une ligne le dessert ; sinon toutes les lignes, sans filtre ni estompage. Le choix de l'utilisateur l'emporte ensuite sur le défaut.
- Choisir une ligne qui ne dessert pas l'arrêt reste permis : l'avertissement « La ligne 1 ne dessert pas l'arrêt « Manège ». » apparaît au-dessus du bouton ; le formulaire vide alors l'arrêt de montée (règle existante : l'arrêt doit appartenir à la ligne).

## Écarts avec la spec (v0.16.0)
1. **Hauteur** : la feuille fait 86 % de la hauteur de l'écran mais **n'est pas extensible en plein écran**. Material 3 (BOM 2024.10) ne permet pas de choisir le cran partiel d'une feuille extensible (il est fixé à 50 %) ; on garde donc un seul cran à 86 % (`skipPartiallyExpanded`).
2. **Lignes de l'arrêt = toute la zone d'arrêt** (tous les quais de la zone, `stop_point.areaRef`), pas seulement le quai : en correspondance on descend souvent d'un quai pour monter à l'autre. Un arrêt sans zone retombe sur ses propres lignes.
3. **Sans GTFS stocké** (aucune `route_color` connue), le masquage des lignes sans couleur ne peut pas s'appuyer sur le GTFS : sont alors masqués les codes purement numériques que la table de repli ne reconnaît pas (navettes de tram 1xx à 4xx, relais) ; les autres lignes restent. Avec un GTFS stocké, la règle est exactement « pas de `route_color` valide = masquée ».
4. **Couleurs** : fonction commune `lineBadgeColors(official, code, name)` (texte blanc ou quasi noir selon le contraste >= 4,5, thème sombre éclairci de 30 % puis ajusté), au lieu du seuil « 3:1 par paliers / texte noir si le blanc passe sous 2:1 » décrit plus haut.
5. **Sections** : « Bus » = G, H1, H2 et tout code commençant par un chiffre ; « Autres » = le reste (Arena, Stade Atlantique, S1, bateaux, Flex'...).
6. **Non vérifié automatiquement** : le toucher du fond (la feuille ferme par son `onDismissRequest`, comme Retour, qui est testé) et `prefers-reduced-motion` (les animations de la feuille suivent le réglage système d'Android, sans code propre). Le bouton ✕ est une cible de 48 dp avec l'étiquette « Fermer le choix de ligne ».
7. **Puces de filtre masquées si l'arrêt est inconnu** : sans arrêt de montée, ou si aucune ligne ne le dessert (ou lecture en échec), la grille n'a ni « Lignes de l'arrêt » ni « Toutes les lignes » : toutes les lignes, sans estompage. Pendant la lecture des lignes de l'arrêt, un indicateur de chargement remplace la grille (pas de saut « toutes » puis « de l'arrêt »). Les lignes lues pour un autre arrêt sont effacées dès que la montée change ; une lecture en échec n'est jamais mise en cache (couleurs relues à l'ouverture suivante).
8. **Hauteur : 86 % de la hauteur disponible** de l'écran (celle de la fenêtre de la feuille, sans la barre d'état), pas de l'écran entier.
9. **Sélection en deux temps** : toucher une pastille la sélectionne (anneau + coche, la taille de la pastille ne change pas), le bouton « Choisir la ligne X » valide ; la spec disait seulement « Bouton bas ». Si le filtre masque la ligne sélectionnée, la sélection est abandonnée.
10. **Avertissement** : la spec dit « avertissement sur le bouton » ; il s'affiche en texte (région vive, annoncé par TalkBack) juste au-dessus du bouton, qui reste actif.
11. **Libellés** : le type « Autres » devient « Autre service » dans la phrase (« Ligne S1, autre service ») ; le champ rempli est une seule cible « Ligne 34 · Bus » avec l'action « Changer de ligne » (le mot « Changer » reste visible mais n'est pas lu en plus).
12. **Test du toucher** : sous Robolectric le toucher réel ne traverse pas la fenêtre de la feuille ; l'estompage non bloquant est vérifié par l'action sémantique (activée, choisissable).
