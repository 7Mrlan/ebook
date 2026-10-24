# JNI looks up the callback and exception by their declared names.
-keep class com.eyue.reader.mobi.NativeMobi { *; }
-keep class com.eyue.reader.mobi.MobiConversionException { public <init>(java.lang.String); }
