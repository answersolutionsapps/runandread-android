# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# Readable stack traces in crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# pdfbox-android: the JPEG 2000 decoder is an optional dependency that we do not ship.
# It is only needed to decode images, never for text extraction.
-dontwarn com.gemalto.jp2.**

# pdfbox-android and epublib look classes and resources up by name. They are only used for
# book import, so keeping them whole costs little and avoids runtime surprises.
-keep class com.tom_roush.** { *; }
-keep class nl.siegmann.epublib.** { *; }

# pdfbox-android only needs Bouncy Castle for encrypted and signed PDFs.
-dontwarn org.bouncycastle.**

# slf4j-android binds through this package by name.
-keep class org.slf4j.impl.** { *; }

# epublib: StAX is referenced by a writer helper that is never used on Android.
-dontwarn javax.xml.stream.**
