# Keep Shizuku UserService and AIDL implementations intact
-keep class com.folio.files.shizuku.** { *; }
-keep class rikka.shizuku.** { *; }
-keep interface com.folio.files.shizuku.** { *; }

# Keep optional archive codec classes referenced reflectively by commons-compress & junrar
-dontwarn org.apache.commons.compress.**
-dontwarn com.github.junrar.**
-dontwarn org.brotli.dec.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**
-dontwarn java.lang.invoke.**
-keep class org.tukaani.xz.** { *; }
-keep class com.github.junrar.** { *; }
