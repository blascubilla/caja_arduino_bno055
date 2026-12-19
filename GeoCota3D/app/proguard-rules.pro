# Puente JavaScript <-> Kotlin del visor 3D (WebView): los métodos anotados
# se llaman por nombre desde viewer.js y no deben ofuscarse ni eliminarse.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
-keep class com.geocota3d.ui.viewer.ViewerBridge { *; }
