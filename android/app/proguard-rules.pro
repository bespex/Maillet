# Jakarta Mail / Eclipse Angus service providers loaded via reflection
-keep class jakarta.mail.** { *; }
-keep class org.eclipse.angus.** { *; }
-keep class com.sun.mail.** { *; }
-keep class jakarta.activation.** { *; }
-keep class org.eclipse.angus.activation.** { *; }
-dontwarn java.beans.**
-dontwarn javax.security.sasl.**
-dontwarn javax.naming.**
-dontwarn java.awt.**
