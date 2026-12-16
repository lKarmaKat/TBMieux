# 07 — Publication future et questions ouvertes

## Précautions à prendre dès maintenant (pour garder la porte ouverte)

| Sujet | Précaution |
|---|---|
| **Nom de l'application** | « TBMieux » contient « TBM », nom/marque du réseau. Acceptable pour un usage personnel ; **risque de refus ou de demande de retrait** en cas de publication (confusion avec l'application officielle). Prévoir la possibilité d'un nom neutre au moment de publier, et ne jamais utiliser le logo ni la charte graphique de TBM. |
| **Non-affiliation** | Mention explicite dans l'écran « À propos » : application indépendante, non affiliée à TBM / Bordeaux Métropole. |
| **Identifiant d'application** | Ne peut plus changer après publication : le choisir définitivement avant (provisoire : `dev.karmakat.tbmieux`). |
| **Données** | Vérifier la licence du jeu de données et les obligations d'attribution, ainsi que les conditions d'usage de l'API (quotas). |
| **Vie privée** | Aucun compte, aucun identifiant publicitaire, aucune statistique, aucune bibliothèque de collecte : le texte de politique de confidentialité sera court, mais il est exigé pour publier. Les seules communications réseau sont : (1) l'API TBM (`bdx.mecatran.com`, passages, perturbations, référentiels) et le GTFS statique (même hôte, `bdx.mecatran.com`, une fois par jour au plus) : le serveur voit l'adresse IP de l'appareil, comme pour toute requête ; (2) **les tuiles et le style de la carte (OpenFreeMap, `tiles.openfreemap.org`)** : en affichant la carte, l'adresse IP de l'appareil et la zone géographique regardée (les tuiles demandées) sont visibles de ce fournisseur, avec un User-Agent `TBMieux/version` ; la position de l'utilisateur n'est demandée (permission de localisation à l'exécution, approximative ou précise) que lorsqu'il touche « Ma position » sur la carte : une seule position ponctuelle, lue sur l'appareil, utilisée pour centrer la carte et lister les arrêts proches, **jamais envoyée, jamais stockée, jamais lue en arrière-plan** ; refuser la permission laisse toute l'application utilisable (les tuiles demandées dépendent de la zone regardée, pas de la position exacte). **Aucune autre donnée n'est envoyée** ; favoris, trajets et réglages restent sur l'appareil (pas de sauvegarde Android). À reprendre tel quel dans la politique de confidentialité. |
| **Signature** | Clé de signature de release à créer et à sauvegarder **hors du dépôt**, le jour où nécessaire ; perdre la clé empêche les mises à jour. |
| **Play Store** | Compte développeur payant (frais unique) et, pour les nouveaux comptes personnels, une phase de test fermé obligatoire avant publication publique : **règle à re-vérifier le jour J**, elle évolue. |
| **Carte (v2)** | Les serveurs de tuiles OpenStreetMap officiels ne sont pas destinés à une application publiée à grande échelle : prévoir un fournisseur de tuiles adapté (conditions et éventuelle clé à étudier). |
| **Fichiers sensibles** | Aucune clé privée, aucun fichier de signature, aucun secret dans le dépôt. Les favoris ne contiennent aucune donnée personnelle. |

## Questions ouvertes

À trancher avec le propriétaire du projet ou à valider par un essai :

1. **Téléphone** : Redmi Note 13 (HyperOS). **Version d'Android à confirmer** (Réglages > À propos du téléphone) ; lanceur et tailles de grille de widgets à relever sur l'appareil.
2. **Identifiant d'application** : `dev.karmakat.tbmieux` convient-il ?
3. **Pastilles de lignes** : simples (code de ligne sur fond neutre) en v1, ou couleurs/pictos officiels des lignes ? Les couleurs sont absentes de SIRI-Lite ; il faudrait lire le GTFS statique (à étudier).
4. **Distinction tram / bus / bateau** : utile à l'affichage ? Même source que ci-dessus.
5. **Rafraîchissement au déverrouillage** : à étudier techniquement (consommation, restrictions Android 15) avant de le promettre.
6. **Perturbations** : accepter l'imprécision « niveau ligne » (aucun message rattaché à un arrêt dans les données observées) ?
7. **Notifications** : une alerte push sur une perturbation de ligne favorite est-elle souhaitée plus tard ? (Hors périmètre v1.)
8. **Sauvegarde Android des favoris** (`allowBackup`) : oui/non.
9. **Quotas de l'API** : à vérifier prudemment avant de monter en fréquence de rafraîchissement.
10. **Cas sans temps réel** (heure théorique seule) : comportement exact à confirmer sur des données réelles.

## Risques identifiés

| Risque | Impact | Parade |
|---|---|---|
| API modifiée ou clé révoquée | Application inopérante | Couche `data/api` isolée ; tests sur jeux de données réels ; message d'erreur clair |
| Rafraîchissement des widgets plus rare que prévu (Doze, économie d'énergie) | Données périmées | Règles d'ancienneté (03), bouton manuel, heure de mise à jour toujours visible |
| Identifiants de lignes/arrêts modifiés par le réseau | Favoris cassés | Statut « obsolète » + proposition de recréation |
| Libellés de direction manquants (74 lignes sans destinations) | Choix de direction ambigu | Résolution en 3 étapes (04), repli sur « Aller / Retour » (décidé en S8) |
| Dérive du périmètre (itinéraires, carte temps réel…) | Retard, complexité | Hors-périmètre explicite (01) |
