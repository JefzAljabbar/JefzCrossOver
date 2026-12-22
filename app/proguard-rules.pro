# Semua kode selain Compose dibiarkan utuh; hanya Compose yang dipangkas (sumber ukuran terbesar).
-dontobfuscate
-keep class !androidx.compose.**,** { *; }
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-dontwarn **
