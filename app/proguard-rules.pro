-dontobfuscate

-keep class com.rk.sshmanager.SshManagerPlugin { *; }
-keep class com.jcraft.jsch.** { *; }
-keepnames class org.bouncycastle.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,SourceFile,LineNumberTable
-dontwarn **
