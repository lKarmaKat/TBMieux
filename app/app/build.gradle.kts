plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.roborazzi)
}

// Extrait de GTFS (specs/exemples/gtfs) embarqué en assets (repli sans réseau) : copié à la compilation, aucune copie à maintenir.
val gtfsSampleAssets = layout.buildDirectory.dir("generated/gtfsAssets")
val copyGtfsSample by tasks.registering(Copy::class) {
    from(rootProject.file("../specs/exemples/gtfs")) { include("*.txt") }
    into(gtfsSampleAssets.map { it.dir("gtfs") })
}
tasks.named("preBuild") { dependsOn(copyGtfsSample) }

// Mode démo hors ligne (build debug seulement) : réponses d'exemple de specs/exemples copiées à la compilation.
val demoAssets = layout.buildDirectory.dir("generated/demoAssets")
val copyDemoAssets by tasks.registering(Copy::class) {
    from(rootProject.file("../specs/exemples")) { include("*.json"); exclude("stoppoints-discovery.json") } // arrêts de démo : src/debug/assets/demo
    into(demoAssets.map { it.dir("demo") })
}
tasks.named("preBuild") { dependsOn(copyDemoAssets) }

android {
    namespace = "dev.karmakat.tbmieux"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.karmakat.tbmieux"
        minSdk = 31
        targetSdk = 35
        versionCode = 32
        versionName = "0.19.3"
        ndk {
            // MapLibre embarque ~15 Mo de natif par ABI : minSdk 31, quasi tous les appareils sont en arm64-v8a.
            // `-PtbmAllAbis` ajoute les autres ABI (émulateur x86_64, appareil 32 bits).
            abiFilters += if (providers.gradleProperty("tbmAllAbis").isPresent) {
                listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            } else {
                listOf("arm64-v8a")
            }
        }
    }

    signingConfigs {
        getByName("debug") {
            // Keystore debug dédié et commité : signature stable entre CI et poste local (pas un secret).
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    sourceSets {
        getByName("main").assets.srcDir(gtfsSampleAssets)
        getByName("debug").assets.srcDir(demoAssets)
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            // Requis par Robolectric (tests DAO Room sur JVM).
            isIncludeAndroidResources = true
            all {
                // Réponses d'exemple de specs/exemples/ lues directement (aucune copie à maintenir).
                // Schémas Room exportés (schemas/.../N.json) lus par le test de migration.
                it.systemProperty("tbmieux.schemas.dir", "$projectDir/schemas/dev.karmakat.tbmieux.data.db.TbmDatabase")
                it.systemProperty("tbmieux.examples.dir", rootProject.file("../specs/exemples").absolutePath)
            }
        }
    }
}

ksp {
    // Export du schéma Room (versionné dans le dépôt pour tester les migrations).
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.reorderable)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.maplibre.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.turbine)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.androidx.glance.appwidget.testing)
    // Mode graphique NATIVE (captures Roborazzi) : bibliothèque native requise, activée seulement par les classes annotées @GraphicsMode.
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
