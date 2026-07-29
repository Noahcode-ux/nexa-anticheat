-injars target/NexaAC-1.0.0.jar
-outjars target/NexaAC-1.0.0-obf.jar

-libraryjars target/proguard-libs

-dontoptimize
-dontshrink
-dontpreverify
-ignorewarnings
-useuniqueclassmembernames
-overloadaggressively
-adaptclassstrings
-printmapping target/proguard-mapping.txt

-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,SourceFile,LineNumberTable

# Bukkit/Paper loads this class from plugin.yml.
-keep public class dev.noahcode.nexaac.NexaAC {
    public <init>();
    public void onEnable();
    public void onDisable();
}

# Bukkit command/listener/event APIs use reflection and inheritance.
-keep class * extends org.bukkit.plugin.java.JavaPlugin { *; }
-keep class * implements org.bukkit.event.Listener { *; }
-keepclassmembers class * {
    @org.bukkit.event.EventHandler <methods>;
}

# Keep public command/API surface stable for Bukkit, REST helpers, and admin tooling.
-keep class dev.noahcode.nexaac.command.** { *; }
-keep class dev.noahcode.nexaac.api.** { *; }

# ProtocolLib wrappers can be sensitive to signatures and anonymous/inner classes.
-keep class dev.noahcode.nexaac.checks.combat.TriggerBotCheck$ProtocolLibHelper { *; }
-keep class dev.noahcode.nexaac.manager.HistoryAndFreezeManager$ProtocolLibHelper { *; }

-dontwarn org.bukkit.**
-dontwarn io.papermc.**
-dontwarn net.kyori.**
-dontwarn com.comphenix.**
-dontwarn net.md_5.**
-dontwarn com.mojang.**
-dontwarn org.jetbrains.**
-dontwarn java.**
-dontwarn javax.**
-dontwarn com.sun.**
-dontwarn jdk.**

-dontnote org.bukkit.**
-dontnote io.papermc.**
-dontnote net.kyori.**
-dontnote com.comphenix.**
-dontnote net.md_5.**
