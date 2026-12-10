package ru.wildberries.pub.analytics.device

public interface WBDeviceInfoProvider {

    public fun getDeviceId(): DeviceId

    public fun isUserNew(): Boolean
}
