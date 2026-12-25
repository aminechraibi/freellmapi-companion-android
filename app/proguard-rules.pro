# OkHttp / Kotlin coroutines / Glance keep rules
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Preserve Glance widget receivers, workers, and action callbacks
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver { *; }
-keep class * extends androidx.glance.appwidget.GlanceAppWidget { *; }
-keep class * implements androidx.glance.appwidget.action.ActionCallback { *; }
-keep class * extends androidx.work.ListenableWorker { *; }

# Preserve non-exported BroadcastReceiver invoked by explicit PendingIntent from Termux
-keep class com.aminechraibi.freellmapicompanion.termux.TermuxResultReceiver { *; }

# Preserve line numbers for diagnostic stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
