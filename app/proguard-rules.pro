# --- smbj (SMB 2/3) -------------------------------------------------------------
# smbj uses reflection for its event bus (mbassador) and factories. Keeping it whole is the
# safe choice; R8 still strips everything from Bouncy Castle that smbj does not reference.
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }
-keepclassmembers class * { @net.engio.mbassy.listener.Handler *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

-dontwarn org.slf4j.**
-dontwarn javax.el.**
-dontwarn org.ietf.jgss.**
-dontwarn javax.security.auth.**
-dontwarn com.sun.security.**
-dontwarn org.bouncycastle.**
-dontwarn java.beans.**
-dontwarn sun.security.**

# Strip debug/verbose logging
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
