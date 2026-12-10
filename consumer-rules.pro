# kotlinx-serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class ru.wildberries.pub.**$$serializer { *; }
-keepclassmembers class ru.wildberries.pub.** {
    *** Companion;
}
-keepclasseswithmembers class ru.wildberries.pub.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# WBAnalytics2 logging API: levels and legacy/default-method bridges must survive R8.
-keep enum ru.wildberries.pub.analytics.LogLevel { *; }

-keep,allowoptimization interface ru.wildberries.pub.analytics.WBAnalytics2Logger { *; }

-keep class ru.wildberries.pub.analytics.WBAnalytics2Logger$DefaultImpls { *; }
-keep class ru.wildberries.pub.analytics.WBAnalytics2$DefaultImpls { *; }