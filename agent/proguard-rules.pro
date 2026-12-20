# Firestore maps documents onto these classes by reflection.
-keep class io.github.mrmcyeet.bouncer.core.** { *; }
-keepattributes Signature,*Annotation*

# Keep real names in error reports.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
