-dontwarn com.google.errorprone.annotations.**
# The Compose accessibility checks (ATF) reference AutoValue annotations that only exist at compile time.
-dontwarn com.google.auto.value.**
# Guava (pulled in by ATF) references a JDK 8 reflection type that is absent from the Android API surface.
-dontwarn java.lang.reflect.AnnotatedType
