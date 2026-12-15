# Keep rules are added per module as dependencies need them.

# JGit: loads parts of itself reflectively (transports, text resources) and references
# JVM-only APIs it never calls on Android.
-keep class org.eclipse.jgit.** { *; }
-dontwarn org.eclipse.jgit.**
-dontwarn javax.management.**
-dontwarn java.lang.management.**
-dontwarn org.ietf.jgss.**
-dontwarn org.slf4j.**
-dontwarn com.jcraft.jsch.**

# PDFBox loads fonts/resources and some classes by name.
-keep class com.tom_roush.** { *; }
-dontwarn com.tom_roush.**
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**

# SVG pictures drawn from model replies.
-keep class com.caverock.androidsvg.** { *; }
-dontwarn com.caverock.androidsvg.**
