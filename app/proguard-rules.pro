# Keep Retrofit/Gson DTO models
-keep class com.timeorganizer.usagetracker.data.api.dto.** { *; }
-keepattributes Signature
-keepattributes *Annotation*

# Stored as JSON in prefs: renamed fields would make an updated app unable to read what the previous one wrote
-keep class com.timeorganizer.usagetracker.ignore.PendingIgnoreOp { *; }
-keep enum com.timeorganizer.usagetracker.ignore.IgnoreOpKind { *; }
-keep class com.timeorganizer.usagetracker.today.KeptBlock { *; }
-keep class com.timeorganizer.usagetracker.today.KeptNextAction { *; }
-keep class com.timeorganizer.usagetracker.watch.CountdownBlock { *; }
-keep class com.timeorganizer.usagetracker.charge.ChargeMonitor$Stored { *; }
-keep class com.timeorganizer.usagetracker.charge.OpenCharge { *; }
-keep class com.timeorganizer.usagetracker.charge.ChargeEntry { *; }
-keep class com.timeorganizer.usagetracker.budget.BudgetFacts { *; }
-keep class com.timeorganizer.usagetracker.budget.PhoneBudget { *; }
-keep class com.timeorganizer.usagetracker.health.KeptHealth { *; }
-keep class com.timeorganizer.usagetracker.health.KeptMedication { *; }
-keep class com.timeorganizer.usagetracker.health.KeptSlot { *; }

# Retrofit
-keepattributes RuntimeVisibleAnnotations, RuntimeInvisibleAnnotations
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation

# Credential Manager finds its Play services provider by reflection (the keep rule its docs ask for)
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** {
  *;
}

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**

# Preserve line numbers for debugging stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
