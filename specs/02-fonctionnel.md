# 02 — Spécification fonctionnelle

## Vocabulaire

| Terme | Définition |
|---|---|
| **Arrêt physique** | Un poteau/quai précis (`StopPoint`, ex. `bordeaux:StopPoint:BP:279:LOC`). Un nom d'arrêt peut correspondre à plusieurs arrêts physiques (un par sens). |
| **Zone d'arrêt** | Regroupement d'arrêts physiques portant le même nom (`StopArea`). |
| **Ligne** | Ligne du réseau (`bordeaux:Line:01:LOC`, code affiché « 1 », nom « Lianes 1 »). |
| **Direction** | Sens de circulation d'une ligne (`DirectionRef` 0 ou 1) et son libellé de destination. |
| **Favori** | Triplet **arrêt physique + ligne + direction**. |
| **Passage** | Une arrivée prévue d'un véhicule à un arrêt (heure théorique + heure prévue temps réel). |

## Écrans

### E1 — Mes favoris (écran d'accueil de l'application)

- Liste des favoris dans l'ordre choisi par l'utilisateur.
- Chaque ligne : pastille avec le code de la ligne, nom de l'arrêt, direction (destination), **2 à 3 prochains passages** (« 4 min », « 12 min »), indicateur de perturbation si la ligne est concernée.
- Tirer pour rafraîchir ; heure de dernière mise à jour visible.
- Appui sur un favori → E3 (détail).
- Bouton « Ajouter un favori » → E2.
- Réordonnancement par glisser-déposer ; suppression par balayage ou menu (avec annulation possible).
- État vide : message explicatif + bouton d'ajout.

### E2 — Ajouter un favori (v1, sans carte)

Deux entrées possibles, au choix de l'utilisateur :

1. **Par recherche d'arrêt** : champ de recherche (insensible à la casse et aux accents) sur le nom d'arrêt → liste de zones d'arrêt → liste des arrêts physiques de la zone avec les lignes qui les desservent → choix de la ligne → choix de la direction → validation.
2. **Par ligne** : liste des lignes → choix de la direction → liste des arrêts de la ligne dans ce sens → validation.

Règles :
- Le choix de la direction propose les libellés de destination lisibles (ex. « ARTIGUES BLANCHERIE »), jamais les codes 0/1 seuls.
- Un favori déjà existant n'est pas dupliqué (message « déjà dans vos favoris »).
- Un aperçu des prochains passages est affiché avant validation, pour confirmer qu'on a choisi le bon sens.
- Depuis l'écran de validation, option « Ajouter aussi un widget pour ce favori » (voir 03-widgets.md).

### E3 — Détail d'un favori

- Prochains passages (jusqu'à ~8) : heure prévue, minutes restantes, écart avec le théorique (« +2 min de retard », « 1 min d'avance »).
- Perturbations et informations actives sur la ligne (texte court, texte long dépliable).
- Actions : supprimer le favori, ajouter un widget.

### E4 — Perturbations

- Liste de toutes les perturbations/informations actives pour les **lignes des favoris**, groupées par ligne ; option pour voir toutes les lignes du réseau.
- Distinction visuelle `Perturbation` (avertissement) / `Information` (neutre).

### E5 — Réglages (minimal)

- Fréquence de rafraîchissement automatique des widgets (au mieux ; voir 03-widgets.md).
- Date de dernière mise à jour du cache arrêts/lignes + bouton « Mettre à jour maintenant ».
- À propos : sources de données, licence, avertissement de non-affiliation.
- **Actualisation à l'écran** (v0.20) : choix du délai entre deux actualisations automatiques pendant que l'appli est ouverte (règle ci-dessous).

### Actualisation automatique pendant que l'appli est ouverte (v0.20)

Demande de KarmaKat : les passages se mettent à jour tout seuls tant que l'appli est ouverte, à un délai qu'il règle lui-même dans Réglages.

- **Écrans concernés** : la liste des favoris (E1) et le détail d'un favori (E3). La fiche d'arrêt de la carte n'est pas concernée pour l'instant (point restant).
- **Quand** : pendant que l'écran est visible (de l'ouverture à la sortie de l'écran ou de l'appli). Aucune requête en arrière-plan, appli réduite ou écran verrouillé.
- **Réglage** (Réglages, section « Actualisation à l'écran ») : une liste à choix unique, délai entre deux actualisations : **Désactivée**, **15 s**, **30 s** (par défaut), **1 min**, **2 min**, **5 min**. Le choix est mémorisé dans les préférences (`DataStore`, clé `live_refresh_seconds`, 0 = désactivée, valeur absente = 30).
- **Comportement** : à l'ouverture, l'actualisation habituelle se fait comme aujourd'hui (règle « au plus une fois toutes les 30 s »). Ensuite, tant que l'écran reste visible, une actualisation a lieu après chaque délai réglé. Le délai se mesure de la **fin** de l'actualisation précédente (ou de celle de l'ouverture) au début de la suivante : avec 0,5 s de latence, un réglage de 15 s donne une actualisation toutes les 15,5 s, et aucun tour n'est sauté par le plafond. E1 actualise tous les favoris, E3 actualise l'arrêt de son favori. Un tour est sauté si une actualisation est déjà en cours.
- **Réglage inférieur à 15 s** : une valeur positive inférieure à 15 s est relevée à 15 s (borne basse `MIN_LIVE_SECONDS`).
- **Silencieuse** : l'actualisation périodique n'affiche pas l'indicateur de chargement (pas de clignotement toutes les 30 s). Un échec reste signalé comme aujourd'hui (message discret, dernières données conservées).
- **Tirer pour rafraîchir** : il garde son indicateur. Pendant une actualisation silencieuse en cours, il n'en lance pas une seconde : il affiche l'indicateur jusqu'à la fin de l'actualisation en cours, qui rend ensuite la main.
- **Plafonds inchangés** : un arrêt n'est jamais interrogé deux fois à moins de 15 s d'intervalle (`RefreshDepartures.MIN_INTERVAL`), ce qui borne le délai minimal à 15 s. Les perturbations gardent leur propre plafond (5 min).
- **Coût** : une requête par arrêt distinct des favoris à chaque tour. Exemple : 6 arrêts à 30 s = 12 requêtes par minute tant que l'écran est ouvert ; à 5 min = 1,2 requête par minute. Le réglage existe pour que KarmaKat choisisse ce compromis.
- **Modification du réglage** : prise en compte à la prochaine ouverture de l'écran (le réglage ne se modifie pas écran visible, puisque Réglages est au premier plan).
- **Accessibilité** : liste à choix unique accessible (rôle « bouton radio », libellé lu par TalkBack pour chaque délai).
- **Points restants** : tests manquants pour l'annulation à ON_STOP pendant un appel réseau dans le détail, pour un double ON_START, pour la relecture du délai à chaque ouverture, pour un favori obsolète dans le détail, et pour la zone tactile de 48 dp. L'appel silencieux de la liste n'est pas annulé à ON_STOP : il se termine seul, sans nouveau tour. Aucun essai sur téléphone pour l'instant (aspect de la liste de réglage, comportement réel à ON_STOP, appli réduite).

## Règles d'affichage des temps

- Toutes les heures de l'API sont en UTC (`...Z`) ; l'affichage se fait en heure **Europe/Paris**.
- **Minutes restantes** = heure prévue temps réel − maintenant, arrondie à la minute inférieure.
  - < 1 min → « Proche » ; ≤ 0 → le passage disparaît de la liste.
  - ≥ 60 min → affichage en heure (« 14:32 »).
- **Bus en retard** : tout (filtrage, tri, disparition) se fait sur l'heure **prévue**, jamais sur la théorique. Un bus dont la théorique est échue (même de 30 min) mais dont la prévue est à venir reste affiché, avec son écart (« +30 min »). stop-monitoring peut ne plus le renvoyer : il est alors complété depuis `estimated-timetable` (`DelayedDepartureSource`, v0.17.1).
- **« Proche »** s'affiche avec une icône monochrome dessinée d'après l'image fournie par KarmaKat (un point et deux arcs de signal), teintée comme les autres icônes de passage (`ic_approaching`), dans la liste, le détail et les widgets ; jamais l'icône seule (le texte reste).
- **Écart** = heure prévue − heure théorique ; affiché seulement si |écart| ≥ 1 min.
- Si seule l'heure théorique est disponible, l'afficher avec un marqueur « théorique » (icône « pas de suivi » + horaire en petit, ex. 14:32) ; ne jamais la présenter comme du temps réel. *(À valider sur des données réelles : cas non encore rencontré.)*
- Aucun passage → « Aucun passage prévu » (et non une erreur). Cas fréquent la nuit et en fin de service.

## Perturbations

- Source : messages généraux SIRI-Lite (voir 04-donnees-api-tbm.md). Observation du 2026-12-15 : **tous** les messages sont rattachés à des **lignes**, aucun à un arrêt précis.
- Conséquence : un favori est signalé « perturbé » dès qu'un message actif (`ValidUntilTime` dans le futur) concerne sa ligne, même si la perturbation touche un autre tronçon de la ligne. Le texte du message permet à l'utilisateur de juger.
- Le canal `Perturbation` déclenche l'indicateur d'avertissement ; le canal `Information` est affiché sans alarme.

## Gestion des erreurs et du hors-ligne

| Situation | Comportement |
|---|---|
| Pas de réseau | Dernières données connues + « il y a X min » ; pas de message bloquant |
| Erreur serveur / délai dépassé | Idem + discret « actualisation impossible » ; nouvelle tentative au prochain rafraîchissement |
| Données trop anciennes (> 15 min) | Passages affichés en grisé, minutes remplacées par les heures prévues |
| Cache arrêts/lignes vide au premier lancement et pas de réseau | Écran explicatif « connexion requise pour la première configuration » |
| Arrêt ou ligne disparu après mise à jour du réseau | Le favori est marqué « obsolète » avec proposition de le supprimer ; jamais supprimé silencieusement |

## Accessibilité et langue

- Interface en **français** uniquement (v1).
- Contrastes suffisants, tailles de police respectant le réglage système, descriptions de contenu pour les icônes (le widget doit rester lisible par TalkBack : « Ligne 1, Manège, direction Artigues Blancherie, prochain passage dans 4 minutes »).
- Thème clair/sombre suivant le système ; couleurs dynamiques (Material You) si disponibles.
