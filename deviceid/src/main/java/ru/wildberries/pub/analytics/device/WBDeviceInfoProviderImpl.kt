package ru.wildberries.pub.analytics.device

import android.content.Context
import java.util.UUID

internal class WBDeviceInfoProviderImpl(
    context: Context,
    private val idGenerator: RandomIdGenerator,
) : WBDeviceInfoProvider {

    private val preferences = context.getSharedPreferences("ru.wildberries.pub.analytics.prefs", Context.MODE_PRIVATE)

    private val deviceId: DeviceId
    private val isUserNew: Boolean

    init {
        var id = getIdFromStorage()
        if (id != null) {
            deviceId = DeviceId(id)
            isUserNew = false
        } else {
            val randomId = createRandomId()
            id = randomId.toString()
            putIdToStorage(id)
            deviceId = deviceIdFrom(randomId)
            isUserNew = true
        }
    }

    override fun getDeviceId() = deviceId

    override fun isUserNew() = isUserNew

    private fun putIdToStorage(id: String) {
        preferences.edit().putString("randomDeviceId", id).apply()
    }

    private fun getIdFromStorage(): String? {
        return preferences
            .getString("randomDeviceId", null)
            ?.takeIf { it.isNotEmpty() }
            ?.let { UUID.fromString(it) }
            ?.let { deviceIdFrom(it).id }
    }

    private fun createRandomId(): UUID {
        return idGenerator.generateId()
    }
}
