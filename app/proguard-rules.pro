-dontobfuscate
-dontoptimize
-keepattributes *
-keep class com.rk.sshmanager.** { *; }
# JSch creates its algorithm classes by name.
-keep class com.jcraft.jsch.** { *; }

-dontwarn **
