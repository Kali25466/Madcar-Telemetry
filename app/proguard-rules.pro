-keep class com.olzhasstik.madplus.account.** { *; }

-keep class com.olzhasstik.madplus.auth.** { *; }

-keep class com.olzhasstik.madplus.leagues.** { *; }
-keepattributes Signature, *Annotation*

-keep class androidx.room.** { *; }
-keep class com.olzhasstik.madplus.account.AccountDatabase { *; }

-keep class org.luaj.** { *; }
-dontwarn org.luaj.**
-dontwarn javax.script.**
-dontwarn java.awt.**
-dontwarn javax.swing.**
-dontwarn org.apache.bcel.**
-dontwarn org.apache.**
