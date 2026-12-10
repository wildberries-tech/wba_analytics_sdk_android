# Consumer ProGuard/R8 rules for the Splitter SDK.

# kotlinx.serialization: splitter wire DTOs (internal) and generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keepclassmembers class ru.wildberries.pub.splitter.impl.data.** {
    *** Companion;
}
-keepclasseswithmembers class ru.wildberries.pub.splitter.impl.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class ru.wildberries.pub.splitter.impl.data.**$$serializer { *; }

# Public API surface (stable names for crash symbolication / Java callers)
-keep,allowoptimization interface ru.wildberries.pub.splitter.api.WBSplitter { *; }
-keep,allowoptimization class ru.wildberries.pub.splitter.api.WBSplitterFactoryKt { *; }
-keep class ru.wildberries.pub.splitter.api.WBSplitter$DefaultImpls { *; }
-keep,allowoptimization class ru.wildberries.pub.splitter.api.WBSplitterConfig { *; }
# error.name is part of the public message/mapping contract: enum names must survive R8
-keep,allowoptimization class ru.wildberries.pub.splitter.api.ConfigError { *; }
-keep,allowoptimization class ru.wildberries.pub.splitter.api.SplitterConfigException { *; }
-keep,allowoptimization interface ru.wildberries.pub.splitter.api.SplitterFetchError { *; }
-keep,allowoptimization class ru.wildberries.pub.splitter.api.SplitterFetchError$* { *; }
