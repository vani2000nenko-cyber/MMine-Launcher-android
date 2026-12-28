# MMine Mobile — release ProGuard rules.
# The Lite web bundle lives in assets and is not touched by R8.
-keepattributes *Annotation*
-keep class com.mmine.launcher.bridge.MMineBridge { *; }
-keep class com.mmine.launcher.** { *; }
-dontwarn org.xmlpull.v1.**
