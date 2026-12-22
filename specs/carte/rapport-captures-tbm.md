> Copie du 2026-12-22. La synthèse à jour est `../13-affichage-tbm.md`. Les images sont dans `tbm-officielle/` (ignoré par git) sous d'autres noms :
> appstore-2 = appstore-carte-marqueurs, appstore-3 = appstore-fiche-tram-a, appstore-4 = appstore-favoris, appstore-5 = appstore-itineraire, appstore-7 = appstore-station-velo,
> keolis-1 = keolis-carte-et-filtres, keolis-2 = keolis-fiche-arret, play-95 = play-info-trafic, caretbus = carbusnews-accueil.

# Arrêts bus et tram : appli TBM officielle contre TBMieux

Date de la recherche : 2026-12-22. Appli iOS courante : 4.25.2 (7/12/2026). Aucun fichier du projet modifié.

## Sources

Toutes les images ont été regardées. Dossier : `tbm-officielle/`.

| Image | Contenu | URL source | Date |
|---|---|---|---|
| appstore-2.jpg | carte avec marqueurs, liste multi-mode | https://apps.apple.com/fr/app/id1492096341 (images obtenues par https://itunes.apple.com/lookup?id=1492096341&country=fr) | visuel de fiche, date inconnue |
| appstore-3.jpg | fiche tram A Stalingrad, véhicule en direct | idem | idem |
| appstore-4.jpg | favoris | idem | idem |
| appstore-5.jpg | itinéraire, pastilles et tracés | idem | idem |
| appstore-7.jpg | station vélo sélectionnée (style de sélection) | idem | idem |
| keolis-1.webp | carte d'accueil, filtres, itinéraire | https://www.keolis.com/newsroom/actualites/keolis-bordeaux-metropole-mobilites-lance-sa-nouvelle-application/ | juillet 2024 |
| keolis-2.webp | fiche d'arrêt multi-lignes et fiche d'une ligne | idem | juillet 2024 |
| play-95.jpg | info trafic | https://play.google.com/store/apps/details?id=com.infotbm.tbm | visuel de fiche |
| caretbus.png | accueil, itinéraire (peu utile pour les arrêts) | https://caretbusnews.fr/les-infos/reseau/bordeaux-metropole-a-son-app-tbm/ | 8/07/2024 |

Vos captures déjà dans le projet (16/12, les plus fiables) : `specs/carte/tbm-officielle-ligne34-clair.jpg` (L34), `...-fiche-1-carte-et-horaires.jpg` (F1), `...-fiche-2-horaires-trafic.jpg` (F2).

Doublons : play-2, 28, 39, 56, 81, 91 = visuels App Store ; merignac-personnalisation.png = keolis-1. Vidéo YouTube de 2022 (yt-5Y0mQlKTt3Y-*) : ancienne appli (v2.0), écartée.

Total exploitable : 9 captures nouvelles du web (dont 2 marginales : appstore-7, caretbus) + 3 déjà dans le projet. Les visuels de magasin sont des compositions marketing : des éléments y sont agrandis ou posés hors du téléphone.

## Correction du rapport précédent

`specs/carte/rapport-arrets-v2.md` (§1.8 et §5) juge les marqueurs « B rouge » et « C violet » non identifiés (services ou parkings ?). Ce sont les arrêts des trams B et C (appstore-2, keolis-1 ; couleurs GTFS E50040 et D35098). Les deux captures de `specs/captures/reference/applitbm/` semblent être des recadrages des visuels appstore-2 et appstore-3. La « pilule Proche » est le temps d'arrivée d'un véhicule, la pilule violette le nom de l'arrêt. La maquette v2 peint le tram B en violet : il est rouge.

## Écarts, par impact visuel

Certitude : VU = sur capture ; TEXTE = décrit ; SUPPOSÉ.

| # | TBM | Preuve | Cert. | TBMieux aujourd'hui | Écart |
|---|---|---|---|---|---|
| 1 | Marqueurs par mode sur la carte : tram = rond à la couleur de la ligne avec la lettre ; bus = petit carré arrondi bleu cyan avec pictogramme de bus, sans numéro, même couleur quelle que soit la ligne | appstore-2, keolis-1, appstore-4 | VU | Un seul rond blanc cerclé de bleu (rayon 7) pour tous (`MapLibreSurface`, `STOP_LAYER`) | Total. Le plus visible |
| 2 | Arrêt tram commun à plusieurs lignes : pastilles côte à côte (C D). Une pastille par quai ou par sens (plusieurs « B » aux Quinconces) | keolis-1, appstore-2 | VU (règle de regroupement SUPPOSÉE) | Un point par quai, amas chiffrés jusqu'au zoom 16 | Fort |
| 3 | Fiche d'une ligne : seuls les arrêts de la ligne restent, en points cerclés à sa couleur sur le tracé ; arrêt courant plus gros ; bulle à la couleur de la ligne avec son nom | L34, F1, appstore-3 | VU | Tracé à la couleur de la ligne (largeur 5) : déjà fait. Mais tous les autres arrêts restent en bleu, aucun point le long du tracé, sélection = rond bleu plein, sans nom | Fort |
| 4 | Forme des pastilles : tram = cercle ; bus = carré (rectangle si code long : 506, BATO) ; car/TER = coins très arrondis | keolis-2, appstore-2/4/5, play-95 | VU | Même rectangle arrondi pour tout, 44x32 dp mini (`LineBadge`) | Fort, partout (widgets à vérifier) |
| 5 | Texte des pastilles toujours blanc | keolis-2, play-95, F1 | VU | Texte sombre si contraste < 4,5 (lianes 00B1EB, vert 76B82A...). Choix d'accessibilité voulu | Fort ; arbitrage fidélité contre contraste (blanc sur 00B1EB : environ 2,4:1) |
| 6 | Tracés des lignes de tram dessinés en permanence sur la carte d'accueil, fins, à leur couleur | keolis-1 | VU | Aucun tracé sans sélection | Moyen à fort |
| 7 | Véhicule en direct : grand rond à la couleur de la ligne avec pictogramme du mode (tram, bus, bateau), halo, bulle « Proche » ou « 3 min » + icône signal | appstore-3 | VU sur visuel marketing (taille réelle inconnue) | Disque rayon 11 avec pointe de cap, sans pictogramme ; texte au toucher seulement (C5) | Moyen à fort |
| 8 | Fiche d'arrêt multi-lignes : icône poteau, nom centré, rangée de toutes les pastilles (tram puis bus, bateau, car) ; puis « Prochains passages », une ligne par passage (pastille, destination, temps, signal, chevron), groupés par ligne et sens | keolis-2 | VU | « Choisissez le sens » : une rangée par couple avec grosse pastille et 2 temps côte à côte | Moyen à fort |
| 9 | Fiche d'une ligne : grande pastille à cheval sur le bord haut de la carte blanche, nom, « → A / B » (tous les terminus), bouton favori ; bloc « Prochains passages » en liste verticale destination à gauche, temps à droite, pilule « Temps réel » | F1, L34, appstore-3, keolis-2 | VU | Pastille centrée dans la fiche, un sens avec menu « (2 sens) », temps côte à côte dans un cadre (« 4 min  12 min ») | Moyen |
| 10 | Temps réel marqué par une icône signal bleue à côté de chaque temps (« 2 min », « Proche ») | appstore-2/3/4, keolis-2 | VU | Convention inverse : icône sur le théorique ; signal seulement pour « Proche » | Moyen. Affichage du théorique chez TBM : non trouvé |
| 11 | Info trafic : badge en coin bas droit de la pastille, 4 états : interruption (croix rouge), perturbation (triangle orange), information (i bleu), normal (coche verte) ; onglets « Aujourd'hui / À venir », « Mon info trafic » | play-95 | VU (dans l'écran trafic ; sur la carte ou la fiche : non vu) | Point rouge en haut à droite (volet) ; niveaux None, Information, Perturbation | Moyen |
| 12 | Palette et surfaces : cartes blanches arrondies séparées sur fond gris très clair, dégradé pastel en tête, accent bleu cyan, police géométrique | F1, F2, keolis-2 | VU | Material 3 à couleurs dynamiques (fiche teintée selon le fond d'écran), feuille d'un seul bloc | Moyen |
| 13 | Position : point bleu avec cône d'orientation | appstore-2 | VU | Point bleu et cercle de précision, sans cône | Faible |
| 14 | « Arrêt accessible » en pilule sur la carte en haut à droite ; symbole fauteuil à côté du nom ailleurs | F1, L34, appstore-3, keolis-2, appstore-5 | VU | Puce en bas de la fiche | Faible |
| 15 | Favoris : carte avec pastille, nom, « → terminus » et 3 passages (destination, temps) ; « Mes favoris » en volet sur la carte d'accueil ; bouton « ☆ Ajouter aux favoris » / « ★ Favori » | appstore-4, caretbus, appstore-3 | VU | Favoris sur un écran à part ; « ☆ Favori » + « + Trajet » | Faible pour les arrêts |
| 16 | Recherche « Où allons-nous ? » (adresses, itinéraires), raccourcis Maison / Travail ; barre d'onglets Accueil, Horaires, Titres, Info trafic, Compte | keolis-1, caretbus | VU | « Rechercher un arrêt » | Faible / hors périmètre probable |
| 17 | Bouton « filtres » : afficher ou masquer arrêts de tram, de bus et cars, gares, pontons, etc. | keolis-1 ; https://www.merignac.com/actualites/un-vent-de-nouveautes-sur-lapplication-mobile-tbm | VU + TEXTE | Pas de filtre | Faible (fonction) |
| 18 | « Tous les horaires » : date, pastilles d'heure, « Peixotto 10h **25** > » | F2 | VU | Reproduit ; heure au format « 10:25 » | Très faible |

## Couleurs et formes, pour référence

Les couleurs GTFS de `domain/LineColors.kt` correspondent à ce qu'on voit : A violet, B rouge, C rose, 16 et 1 cyan (lianes), 25 et 28 turquoise (principales), 30, 34, 60, 65 vert (locales), G bleu pétrole, BATO cyan.

## Non trouvé

- Thème sombre officiel : aucune image. On ne sait pas s'il existe.
- Seuils de zoom (quand les carrés bus et les pastilles tram apparaissent, disparaissent ou se regroupent) et amas.
- Ce qui se passe au toucher d'un marqueur bus sur la carte (fiche, bulle).
- Les grands marqueurs à anneau d'appstore-2 (tram violet, rouge, bus bleu et vert) : sélection, véhicule ou simple agrandissement marketing. SUPPOSÉ : style de l'objet sélectionné (appstore-7 le montre pour une station vélo).
- Terminus et correspondances le long du tracé (marquage particulier ?).
- Horaire théorique, « données indisponibles », retard, arrêt supprimé ou dévié, perturbation sur la carte et la fiche.
- Recherche d'un arrêt (résultats), écran « Horaires » (choix de ligne).
- infotbm.com : la page de l'appli répond « Accès refusé » aux requêtes automatiques. Aucun article Sud Ouest ou actu.fr trouvé, aucun tutoriel utile.

## Captures à faire sur votre téléphone (par priorité)

1. Carte d'accueil au même endroit (Quinconces par exemple) à 4 ou 5 niveaux de zoom, du plus large au plus serré.
2. Toucher un arrêt de bus, puis un arrêt de tram : marqueur sélectionné et fiche à mi-hauteur.
3. Arrêt desservi par plusieurs lignes (Stalingrad, Quinconces) : fiche entière.
4. Une ligne de tram et une ligne de bus sélectionnées, dézoomées jusqu'au terminus.
5. Un véhicule en direct sur la carte, et ce qui s'affiche en le touchant.
6. La même fiche avec le téléphone en thème sombre.
7. Fiche avec passages théoriques (tôt le matin ou tard), et une ligne perturbée (carte et fiche).
8. Recherche d'un arrêt par son nom, onglet « Horaires », écran des filtres.
