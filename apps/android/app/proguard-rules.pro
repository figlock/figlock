# UniFFI's generated Kotlin reaches the Rust library through JNA: JNA looks up Library and Structure
# subclasses and their fields by name, and the generated callback and result types are filled in from native
# code. Without these rules R8 renames them and the first call into the core fails at runtime. A release build
# runs the instrumented smoke test (FfiSmokeTest) so a missing rule fails CI, not a customer.
-dontwarn java.awt.*
-keep class com.sun.jna.* { *; }
-keepclassmembers class * extends com.sun.jna.* { public *; }
-keep class uniffi.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
-keep class com.figlock.android.CoreCheck { *; }

# The instrumented test APK is shrunk separately and R8 cannot see which app-side classes it calls, so without
# these rules it strips the Kotlin stdlib and androidx.tracing pieces the AndroidX test runner needs and the
# runner crashes before any test starts (the smoke run against the release build).
-keep class androidx.tracing.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.** { *; }

# The auth tests (GoogleSessionTest, KeystoreSealerTest) address these classes by name, and the test APK is shrunk
# separately, so R8 would rename them in the app and the tests would not find them. Keeping the package still runs
# AppAuth, org.json and the Keystore through R8 in the release smoke test.
-keep class com.figlock.android.auth.** { *; }
# The vault tests address the vault package by name for the same reason.
-keep class com.figlock.android.vault.** { *; }

# WorkManager (SyncWork) starts at app launch and Room builds its database by reflection: it looks up the no-argument
# constructor of the generated *_Impl class. R8 strips that constructor in a release build and the app crashes before
# the first screen (NoSuchMethodException: androidx.work.impl.WorkDatabase_Impl.<init>).
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# The same holds for the rest of what the instrumented tests address by name: the autofill package, the application
# class (SyncWorkTest calls FigLockApp.overrideDrive) and the Compose InputMode the compose test rule reads.
-keep class com.figlock.android.autofill.** { *; }
-keep class com.figlock.android.FigLockApp { *; }
-keep class androidx.compose.ui.input.InputMode** { *; }
# The tests also call library API inside the app (ComposeUiTestConfig reads Dp.Companion, SyncWorkTest uses
# WorkManager.Companion and ListenableWorker.Result.retry()), and R8 would otherwise merge or rename those members.
-keep class androidx.compose.ui.unit.** { *; }
-keep class androidx.work.** { *; }
