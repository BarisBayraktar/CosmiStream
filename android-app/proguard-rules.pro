# R8 rules for CosmiStream (release builds).
# Library rules shipped inside AARs/JARs (Media3, AndroidX, kotlinx.serialization) are applied automatically.

# libtorrent4j: SWIG-generated JNI bindings. Native code looks up these classes, fields and methods
# (including director callbacks such as alert dispatch) by name, so nothing in the package may be
# renamed or removed.
-keep class org.libtorrent4j.** { *; }
-keepclassmembers class org.libtorrent4j.** { native <methods>; }
-dontwarn org.libtorrent4j.**

# Keep line numbers in crash reports; the mapping file (build/outputs/mapping/release) maps names back.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
