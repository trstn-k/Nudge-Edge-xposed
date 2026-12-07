-keepattributes *Annotation*
-keepclassmembers class com.nudge.edge.** { *; }
-keep class com.nudge.edge.service.ShizukuInputService { <init>(...); }
-keep class com.nudge.edge.service.IShizukuInputService* { *; }
-keep class com.nudge.edge.service.IShizukuInputCallback* { *; }

# Back-gesture Xposed hook: entry class is named in META-INF/xposed/java_init.list and runs inside SystemUI.
-keep class com.nudge.edge.xposed.BackHookModule { *; }
-dontwarn io.github.libxposed.**
