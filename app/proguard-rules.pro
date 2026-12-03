# PdfBox-Android optional JPEG2000 decoder isn't bundled
-dontwarn com.gemalto.jp2.**
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }

# OpenCV Java bindings are called from native code
-keep class org.opencv.** { *; }
