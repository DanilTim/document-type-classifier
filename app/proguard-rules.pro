-keep class org.tensorflow.** { *; }
-keep class com.google.mlkit.** { *; }
-keepclassmembers class * {
    @org.tensorflow.lite.annotations.UsedByReflection *;
}
