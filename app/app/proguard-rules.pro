# Règles R8 spécifiques au projet (les règles par défaut d'Android sont déjà appliquées).
# Les bibliothèques (Retrofit, OkHttp, Room, WorkManager, kotlinx.serialization) embarquent leurs
# propres règles de conservation (consumer rules) ; on ne couvre ici que ce qui est propre au projet.

# --- kotlinx.serialization : conserver les sérialiseurs générés des DTO ---------------------------
-keepattributes *Annotation*, InnerClasses, Signature, RuntimeVisibleAnnotations
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class dev.karmakat.tbmieux.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class dev.karmakat.tbmieux.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class dev.karmakat.tbmieux.**$$serializer { *; }

# --- Retrofit : interface d'API lue par réflexion/proxy ------------------------------------------
-keep,allowobfuscation interface dev.karmakat.tbmieux.data.api.TbmApi
-keepattributes Exceptions

# --- Room : la base et ses DAO sont instanciés par réflexion (classes *_Impl) ---------------------
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# --- WorkManager : workers instanciés par réflexion ----------------------------------------------
-keep class * extends androidx.work.ListenableWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters);
}

# --- Widget Glance (S5) --------------------------------------------------------------------------
# Les règles de glance-appwidget conservent déjà les ActionCallback ; on les répète pour les nôtres (instanciés par réflexion
# depuis l'action sérialisée dans le PendingIntent : constructeur sans argument obligatoire) et on garde le récepteur et
# l'activité de configuration (déclarés dans le manifeste, donc déjà conservés par aapt2 : ceinture et bretelles).
-keep class dev.karmakat.tbmieux.widget.RefreshWidgetCallback { <init>(); }
-keep class * extends androidx.glance.appwidget.action.ActionCallback { <init>(); }
-keep class dev.karmakat.tbmieux.widget.TbmieuxWidgetReceiver { <init>(); }
-keep class dev.karmakat.tbmieux.widget.WidgetConfigActivity { <init>(); }

# --- OkHttp : plates-formes TLS optionnelles absentes d'Android ----------------------------------
-dontwarn okhttp3.internal.platform.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
