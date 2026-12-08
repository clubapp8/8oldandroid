# hev-socks5-tunnel registers its natives against this exact class (JNI RegisterNatives).
-keep class hev.htproxy.TProxyService { *; }
-keepclasseswithmembernames class * { native <methods>; }

# tun2socks registers its natives by name (Java_app_vpn8_Tun2Socks_*).
-keep class app.vpn8.Tun2Socks { *; }

# sing-box (libbox, built with gomobile): Go <-> Java bindings are looked up by name.
-keep class go.** { *; }
-keep class io.nekohasekai.** { *; }
-dontwarn go.**
-dontwarn io.nekohasekai.**

# Open-source app: keep shrinking but do not obfuscate names (reduces Play Protect false positives).
-dontobfuscate

# The browser sign-in page calls the app through a JavaScript interface; R8 must keep those methods.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
