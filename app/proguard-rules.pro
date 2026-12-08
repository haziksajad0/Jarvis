# Release ProGuard / R8 keep rules for Google Play App Bundle (AAB) & APK

-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve Room entities, DAOs, and database classes
-keep class com.example.data.db.** { *; }

# Preserve WorkManager background workers
-keep class com.example.device.RoutineWorker { *; }

# Preserve AI command & telemetry data models
-keep class com.example.ai.** { *; }
-keep class com.example.device.ActionExecutionStatus { *; }

# Preserve Kotlin coroutines & Firebase AI Logic runtime metadata
-keepattributes RuntimeVisibleAnnotations,Signature,InnerClasses,EnclosingMethod
