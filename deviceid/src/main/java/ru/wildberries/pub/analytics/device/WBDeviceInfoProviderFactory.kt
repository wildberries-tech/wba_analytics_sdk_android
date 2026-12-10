package ru.wildberries.pub.analytics.device

import android.content.Context

/**
 * Returns the process-wide [WBDeviceInfoProvider] backed by SharedPreferences.
 *
 * The first call creates the provider (and a persisted device id on first run); later calls
 * return the same instance, so every in-process consumer sees one [WBDeviceInfoProvider.isUserNew]
 * answer. The first caller's `applicationContext` is retained.
 *
 * @param context any [Context]; only its `applicationContext` is stored.
 */
public fun WBDeviceInfoProvider(context: Context): WBDeviceInfoProvider =
    DeviceIdProviderSingleton.get(context)

internal object DeviceIdProviderSingleton {

    @Volatile
    private var instance: WBDeviceInfoProvider? = null

    fun get(context: Context): WBDeviceInfoProvider =
        instance ?: synchronized(this) {
            instance ?: WBDeviceInfoProviderImpl(
                context = context.applicationContext,
                idGenerator = RandomIdGenerator(),
            ).also { instance = it }
        }
}
