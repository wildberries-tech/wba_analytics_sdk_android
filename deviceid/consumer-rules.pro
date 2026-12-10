# Public API surface (FQNs are ABI for :library and hosts).
-keep,allowoptimization interface ru.wildberries.pub.analytics.device.WBDeviceInfoProvider { *; }
-keep class ru.wildberries.pub.analytics.device.WBDeviceInfoProvider$DefaultImpls { *; }
-keep,allowoptimization class ru.wildberries.pub.analytics.device.DeviceId { *; }

# Internal API (technical types referenced from :library; not for host use).
-keep,allowoptimization interface ru.wildberries.pub.analytics.device.IdGenerator { *; }
-keep,allowoptimization class ru.wildberries.pub.analytics.device.RandomIdGenerator { *; }
