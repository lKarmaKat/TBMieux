# Installer TBMieux (APK debug)

Guide pour installer l'APK de test de TBMieux sur un téléphone Android (testé sur Xiaomi / HyperOS). Android 12 ou plus récent est nécessaire.

## 1. Récupérer l'APK

L'APK debug est produit par la CI (artefact du workflow) ou par `cd app && ./gradlew assembleDebug` ; le fichier est `app/app/build/outputs/apk/debug/app-debug.apk`. Copiez-le sur le téléphone (câble USB, Drive, messagerie...).

## 2. Autoriser l'installation (sources inconnues)

1. Ouvrez le fichier `app-debug.apk` depuis le gestionnaire de fichiers du téléphone.
2. Android indique que l'installation depuis cette source est bloquée : appuyez sur **Paramètres**, puis activez **Autoriser depuis cette source** pour l'application qui a ouvert le fichier (Fichiers, Chrome, Drive...).
3. Revenez en arrière et appuyez sur **Installer**. Sur HyperOS, un contrôle de sécurité peut s'afficher quelques secondes : choisissez **Installer quand même** si on vous le propose.
4. Une fois l'installation terminée, vous pouvez retirer l'autorisation donnée à l'application source.

## 3. Réglages HyperOS pour l'actualisation des widgets

HyperOS (comme MIUI) arrête agressivement les applications en arrière-plan. Sans les réglages ci-dessous, les widgets risquent de ne pas s'actualiser seuls.

1. **Démarrage automatique** : Paramètres, Applications, Gérer les applications, TBMieux, activer **Démarrage automatique**.
2. **Économie de batterie** : dans la même fiche TBMieux, **Économie de batterie** (ou Batterie), choisir **Aucune restriction**.
3. **Verrouiller dans les applications récentes** : ouvrez la liste des applications récentes, appui long sur la carte de TBMieux, puis appuyez sur le cadenas.

L'application rappelle ces étapes dans ses réglages (engrenage en haut de l'écran d'accueil, section « Économie de batterie »). Même avec ces réglages, l'actualisation automatique n'est jamais garantie : le bouton d'actualisation du widget, l'ouverture de l'application et le déverrouillage du téléphone restent les moyens fiables d'obtenir des passages à jour.

## 4. Poser un widget

1. Ouvrez TBMieux et ajoutez au moins un favori (arrêt, ligne, direction).
2. Appui long sur un espace libre de l'écran d'accueil, puis **Widgets**, puis **TBMieux**.
3. Faites glisser le widget à l'endroit voulu : l'écran de configuration s'ouvre. Cochez un ou plusieurs favoris (au plus 6, dans l'ordre voulu) puis **Valider**. **Annuler** ne pose aucun widget.
4. Redimensionnez à volonté : petit (un favori), moyen ou grand (liste de favoris).
5. Autre voie : depuis le détail d'un favori dans l'application, bouton **Ajouter un widget**.

Pour modifier les favoris d'un widget posé : appui long sur le widget, puis la reconfiguration.

## 5. Mettre à jour par-dessus

Installez simplement le nouvel `app-debug.apk` par-dessus l'ancien (même procédure que l'installation). Les favoris, les widgets et les réglages sont conservés : ne désinstallez pas l'application avant. Si Android refuse la mise à jour (« application non installée »), c'est que l'APK précédent a été signé avec une autre clé de debug : la désinstallation efface alors les favoris, à ne faire qu'en dernier recours.
