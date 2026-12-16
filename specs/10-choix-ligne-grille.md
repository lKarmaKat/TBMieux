# 10 — Choix de la ligne : grille de pastilles (maquette)

Maquette : `specs/lignes/maquette-grille-lignes.html` (clair/sombre, bottom sheet/plein écran, lignes de l'arrêt/toutes). **En attente de validation de KarmaKat.**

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
