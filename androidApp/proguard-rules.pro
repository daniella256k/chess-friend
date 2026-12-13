# R8 rules for the release build. Most libraries ship their own (kotlinx.serialization,
# coroutines, OkHttp, Compose); these cover what's left. Check a release build on a phone
# after changing them: what R8 breaks only shows at runtime.

# Ktor and OkHttp mention logging and platform classes that aren't on Android; they're never used.
-dontwarn org.slf4j.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn java.lang.management.**

# ONNX Runtime (the Maia opponent): its native code looks these classes up by name.
-keep class ai.onnxruntime.** { *; }

# Windows DPAPI (config's Dpapi) uses JNA, which is left out of the Android build; Android
# never calls it, as it encrypts keys with the Keystore instead.
-dontwarn com.sun.jna.**
