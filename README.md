# TBMieux

Application Android personnelle qui complète l'application officielle des transports en commun de Bordeaux Métropole (TBM) : des **favoris** (arrêt + ligne + direction) et surtout des **widgets** sur l'écran d'accueil, ce que l'application officielle ne propose pas.

> Projet à usage personnel. Non affilié à TBM / Bordeaux Métropole. Les données proviennent de l'open data du réseau.

## Statut

- Spécifications : [`specs/`](specs/README.md).
- Code : [`app/`](app/README.md) (projet Gradle Android, module `:app`).
- Avancement : tranche S0 (socle : projet Compose minimal, CI, APK debug) terminée, en attente de validation ; voir [`specs/06-plan-versions.md`](specs/06-plan-versions.md).
- Installation sur téléphone (APK debug, HyperOS, widgets, mise à jour) : [`docs/installation.md`](docs/installation.md).
- Build : `cd app && ./gradlew assembleDebug` (APK dans `app/app/build/outputs/apk/debug/`).
