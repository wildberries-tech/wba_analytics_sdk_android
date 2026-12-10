package ru.wildberries.pub.analytics.device

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.UUID

internal class DeviceIdDerivationTest {

    @Test
    fun samePersistedUuidMapsToStableShortId() {
        val uuid = UUID.fromString("123e4567-e89b-42d3-a456-426614174000")
        val expected = uuid.leastSignificantBits.toULong().toString()

        assertEquals(expected, deviceIdFrom(uuid).id)
        assertEquals(expected, deviceIdFrom(uuid).id)
        assertEquals(expected, deviceIdFrom(UUID.fromString(uuid.toString())).id)
    }

    @Test
    fun leastSignificantBitsAreReadAsUnsigned() {
        assertEquals("18446744073709551615", deviceIdFrom(UUID(0L, -1L)).id)
        assertEquals("9223372036854775808", deviceIdFrom(UUID(0L, Long.MIN_VALUE)).id)
        assertEquals("0", deviceIdFrom(UUID(0L, 0L)).id)
    }

    @Test
    fun mostSignificantBitsDoNotAffectShortId() {
        val leastSignificantBits = 0x0123456789abcdefL

        assertEquals(
            deviceIdFrom(UUID(0L, leastSignificantBits)).id,
            deviceIdFrom(UUID(-1L, leastSignificantBits)).id,
        )
    }
}
