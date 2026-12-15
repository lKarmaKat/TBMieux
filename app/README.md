# app/

Code de l'application Android (projet Gradle). Voir [`../specs/05-architecture.md`](../specs/05-architecture.md).

## Compiler

Prérequis : JDK 17 et le SDK Android (plateforme 35, build-tools 35.0.0).

- Android Studio : ouvrir le dossier `app/`.
- En ligne de commande :

```
cd app
./gradlew assembleDebug testDebugUnitTest lintDebug
```

Si le SDK n'est pas détecté, définir `ANDROID_HOME` ou créer `app/local.properties` (ignoré par git) avec `sdk.dir=/chemin/vers/sdk`.

## APK

L'APK debug est produit dans `app/app/build/outputs/apk/debug/app-debug.apk`. La CI GitHub Actions le publie en artefact (`tbmieux-debug-apk`) à chaque push et pull request.
