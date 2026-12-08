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
