# The application's only own rule: its entry point. Rules for libraries come from their jars.
-keep class consumer.MainKt { public static void main(java.lang.String[]); }

# Optional platforms of OkHttp and compile-only annotations, absent from a plain JVM.
-dontwarn android.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
