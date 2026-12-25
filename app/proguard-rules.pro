# OkHttp / Kotlin coroutines / Glance keep rules
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Preserve Glance widget receivers and workers
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver { *; }
-keep class * extends androidx.glance.appwidget.GlanceAppWidget { *; }
-keep class * extends androidx.work.ListenableWorker { *; }

# Preserve BroadcastReceiver invoked by explicit PendingIntent from Termux
-keep class com.example.termux.TermuxResultReceiver { *; }

# Preserve line numbers for diagnostic stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
