# kotlinx.serialization, Compose, WorkManager and Google Mobile Ads ship their own R8 rules.
# Keep line numbers so crash reports from Play Console can be read (with the mapping file).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Play's rating library mentions this annotation without shipping it. Annotations for Google's own
# build tools do nothing at run time.
-dontwarn com.google.android.gms.common.annotation.NoNullnessRewrite
