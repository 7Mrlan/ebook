# ERead release shrinking rules.
#
# Readium 3.4.0 (all eight AARs) and androidx.pdf ship no consumer ProGuard rules
# (verified by unpacking the AARs), yet their format parsers, WebView bridges and
# media services are reached reflectively or through string-named providers that
# R8 cannot trace. They are kept whole; the measured cost is a few MB of dex
# against a real risk of runtime ClassNotFound in the reader.
-keep class org.readium.** { *; }
# JNI resolves the subset entry point by this class and method name.
-keep class com.eyue.reader.engine.FontSubsetNative { *; }
-keep class androidx.pdf.** { *; }

# pdfbox-android registers BouncyCastle's JCE provider and resolves algorithms by
# provider name at runtime; whole-package keeps those string references valid.
# The pqc/*.properties lookup tables are dropped in build.gradle.kts instead.
-keep class org.bouncycastle.** { *; }
-keep class com.tom_roush.** { *; }

# Crash stacks must stay attributable together with the archived mapping.txt
# (see scripts/build-release.sh).
-keepattributes SourceFile,LineNumberTable

# Reflection readers (WebView bridges, JCA lookups, Compose tooling) inspect
# annotations and generic signatures at runtime.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Room instantiates its generated *_Impl subclasses (e.g. WorkDatabase_Impl
# inside WorkManager) reflectively through the no-arg constructor. R8's
# optimization passes under proguard-android-optimize.txt (notably horizontal
# class merging) can drop that constructor, which crashes before any UI at
# androidx.startup time - observed on the 2.0.2 release build.
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# pdfbox's JPX (JPEG2000) filter references an optional gemalto JP2 library that
# was never packaged: the class is absent at runtime today, so JPEG2000 images
# inside PDFs already fall back to pdfbox's error path. -dontwarn only silences
# the compile-time reference; it does not change that runtime behavior.
-dontwarn com.gemalto.jp2.**

