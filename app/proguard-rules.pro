# Tessera Keyboard ProGuard / R8 Rules

# Keep Moshi generated adapters and annotated models
-keep @com.squareup.moshi.JsonClass class * { *; }
-keepclassmembers class com.example.api.** { *; }

# Keep Retrofit service interfaces and method signatures
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations
-keep interface com.example.api.** { *; }

# Keep custom Views instantiated from XML layouts
-keepclassmembers class com.example.ui.** extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Keep AndroidX Autofill inline suggestion classes
-keep class androidx.autofill.inline.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn retrofit2.**
