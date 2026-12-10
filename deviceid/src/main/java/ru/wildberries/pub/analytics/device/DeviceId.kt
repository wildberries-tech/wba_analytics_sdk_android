package ru.wildberries.pub.analytics.device

import java.util.UUID

@JvmInline
public value class DeviceId(public val id: String)

/**
 * Short device-id form: unsigned decimal of [UUID.getLeastSignificantBits].
 *
 * Frozen: the persisted raw UUID under `randomDeviceId` must keep resolving to the same value.
 * Most significant bits and the UUID variant are not used.
 */
internal fun deviceIdFrom(uuid: UUID): DeviceId = DeviceId(uuid.leastSignificantBits.toULong().toString())
