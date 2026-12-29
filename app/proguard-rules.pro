# Keep class/method names readable for static security scanners while shrinking unused code.
-dontobfuscate

# Keep ContentProviders registered in AndroidManifest
-keep class com.alice.tusi.provider.** { *; }
