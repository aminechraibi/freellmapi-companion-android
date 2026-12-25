# OkHttp / Kotlin coroutines / Glance keep rules
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# WorkManager & Room (room-runtime 2.6.1 consumer rules only keep the class name
# without { <init>(); }, which causes R8 full mode to strip the reflectively invoked
# no-arg constructor of WorkDatabase_Impl and crash inside WorkManagerInitializer).
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class androidx.work.impl.WorkDatabase_Impl {
    <init>();
}
-keep class androidx.work.impl.WorkDatabase_AutoMigration_*_Impl {
    <init>();
}

# AndroidX Startup Initializers & WorkManager reflective factories
-keep class * implements androidx.startup.Initializer {
    <init>();
}
-keep class androidx.work.WorkManagerInitializer {
    <init>();
}
-keep class * extends androidx.work.InputMerger {
    <init>();
}
-keep class * extends androidx.work.ListenableWorker { *; }

# Preserve Glance widget receivers, widgets, and action callbacks
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver { *; }
-keep class * extends androidx.glance.appwidget.GlanceAppWidget { *; }
-keep class * implements androidx.glance.appwidget.action.ActionCallback { *; }

# Preserve non-exported BroadcastReceiver invoked by explicit PendingIntent from Termux
-keep class com.aminechraibi.freellmapicompanion.termux.TermuxResultReceiver { *; }

# Preserve line numbers for diagnostic stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
