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

# NewPipeExtractor (official YouTube channels): the timeago patterns are looked up by class name per language,
# Rhino runs YouTube's player JavaScript (n / signature deobfuscation) and creates classes reflectively, and the
# protobuf-lite request messages are (de)serialised through reflection on their fields.
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }
-keep class org.schabi.newpipe.extractor.services.youtube.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.** { *; }
-keep class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.mozilla.classfile.**
-dontwarn javax.script.**
-dontwarn java.beans.**
-dontwarn jdk.dynalink.**
-dontwarn org.jsoup.**
-dontwarn com.google.re2j.**
-dontwarn javax.annotation.**

# youtubedl-android (yt-dlp downloads & Kodi Python 3 runtime): Jackson maps yt-dlp's JSON onto these classes by
# reflection, and commons-compress 1.12 registers ZipExtraField implementations via Class.newInstance() during
# libpython.zip.so extraction (stripping their no-arg constructors breaks YoutubeDL.init() in release builds).
-keep class com.yausername.** { *; }
-keep class org.apache.commons.compress.** { *; }
-keep class org.apache.commons.io.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn com.fasterxml.jackson.databind.ext.**
-dontwarn org.apache.commons.compress.**
-dontwarn org.apache.commons.io.**

# libvlc-all (playback fallback): JNI native bindings and callbacks invoked from libvlcjni.so.
-keep class org.videolan.libvlc.** { *; }
-keepclassmembers class org.videolan.libvlc.** { native <methods>; }
-dontwarn org.videolan.libvlc.**

# UnifiedPush 3.x connector & service/worker entry points (Sunup, ntfy, etc.)
-keep class org.unifiedpush.android.** { *; }
-keep class app.cosmistream.android.CosmiPushService { *; }
-keep class app.cosmistream.android.ReleaseCheckWorker { *; }
-dontwarn org.unifiedpush.android.**

# CloudStream plugins (.cs3) are loaded at runtime with DexClassLoader and call into the CloudStream library and
# its dependencies by name, so none of these may be renamed or removed (R8 cannot see the plugins' code).
-keep class com.lagradost.** { *; }
-keep class app.cosmistream.android.cs.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.** { *; }
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-keep class org.jsoup.** { *; }
-keep class com.fleeksoft.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep class io.ktor.** { *; }
-keep class dev.whyoleg.** { *; }
-keep class org.schabi.newpipe.** { *; }
-keep class com.uwetrottmann.tmdb2.** { *; }
-keep class com.google.gson.** { *; }
-keep class retrofit2.** { *; }
-keep class me.xdrop.fuzzywuzzy.** { *; }
-keep class me.xdrop.diffutils.** { *; }
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault
-dontwarn com.lagradost.**
-dontwarn okhttp3.**
-dontwarn kotlinx.**
-dontwarn io.ktor.**
-dontwarn dev.whyoleg.**
-dontwarn com.fleeksoft.**
-dontwarn retrofit2.**
-dontwarn com.uwetrottmann.tmdb2.**

# youtubedl-android's ffmpeg is reached by reflection (YtDlp.ensureInit).
-keep class com.yausername.ffmpeg.** { *; }
