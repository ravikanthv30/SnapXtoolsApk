# Keep ONNX Runtime and Kotlin serialization classes intact if minify is enabled later
-keep class ai.onnxruntime.** { *; }
-keepattributes *Annotation*, Signature
-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
}
