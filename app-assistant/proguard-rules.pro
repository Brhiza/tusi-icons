# Keep AIDL service bound by Shizuku inside the shell process
-keep class com.alice.toast.assistant.IShellService { *; }
-keep class com.alice.toast.assistant.IShellService$* { *; }
-keep class com.alice.toast.assistant.privilege.ShellUserService { *; }

# Shizuku
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }

# libadb-android, Conscrypt, BouncyCastle (keep only self-signed cert path)
-keep class io.github.muntashirakon.adb.** { *; }
-keep class org.conscrypt.** { *; }
-keep class org.bouncycastle.asn1.x500.style.BCStyle { *; }
-keep class org.bouncycastle.asn1.x500.X500Name { *; }
-keep class org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder { *; }
-keep class org.bouncycastle.cert.jcajce.JcaX509CertificateConverter { *; }
-keep class org.bouncycastle.operator.jcajce.JcaContentSignerBuilder { *; }
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn javax.naming.**
