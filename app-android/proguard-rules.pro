# What the shrinker cannot see (docs/features/android-release.md).

# Crash reports stay readable: line numbers are kept, names go into mapping.txt.
-keepattributes SourceFile,LineNumberTable,*Annotation*,InnerClasses,Signature
-renamesourcefileattribute SourceFile

# The 3D atlas and the web panel call these from the page.
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }

# Notebooks are read and written through these generated readers.
-keepclassmembers class app.anotelly.** { *** Companion; }
-keepclasseswithmembers class app.anotelly.** { kotlinx.serialization.KSerializer serializer(...); }

# Words saved in settings are the names of these choices.
-keepclassmembers enum app.anotelly.** { <fields>; public static **[] values(); public static ** valueOf(java.lang.String); }

# The ink library's and ML Kit's native code look their classes up by name.
-keep class androidx.ink.** { *; }
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }

# Reading PDFs: optional parts the app does not use.
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**

# Room makes its databases by name through their empty constructor (WorkManager's own one, used for reminders). Without this the app
# ends at once when it starts; seen on a tablet on 24 December 2026.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
# The same for the jobs WorkManager starts by name.
-keep class * extends androidx.work.ListenableWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }
