# Keep WebView JavaScript bridge methods intact under R8 minification
-keepclassmembers class com.example.webapp.StudyJsBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface

# Keep annotations and line numbers for readable crash diagnostics
-keepattributes *Annotation*,SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep org.json classes referenced by MCP JSON-RPC engine
-keep class org.json.** { *; }

# Suppress harmless warnings for optional Android/Kotlin classes
-dontwarn kotlin.annotations.**
-dontwarn javax.annotation.**
