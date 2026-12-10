-keepattributes *Annotation*
-keepclassmembers class com.nudge.edge.** { *; }
-keep class com.nudge.edge.service.ShizukuInputService { <init>(...); }
-keep class com.nudge.edge.service.IShizukuInputService* { *; }
-keep class com.nudge.edge.service.IShizukuInputCallback* { *; }

# [nudge+] keep the Vector module entry
# Back-gesture Xposed hook: entry class is named in META-INF/xposed/java_init.list and runs inside SystemUI.
-keep class com.nudge.edge.xposed.BackHookModule { *; }
-dontwarn io.github.libxposed.**
# [/nudge+]
# [nudge+] root service: libsu starts it by class name in the root process
-keep class com.nudge.edge.plus.PlusRootService { <init>(); }
# [/nudge+]
