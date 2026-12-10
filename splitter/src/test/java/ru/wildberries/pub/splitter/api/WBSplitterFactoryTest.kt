package ru.wildberries.pub.splitter.api

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import ru.wildberries.pub.analytics.device.DeviceId
import ru.wildberries.pub.splitter.StoreHarness
import ru.wildberries.pub.splitter.impl.createSplitter
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Factory resolution/laziness through the createSplitter seam; header mapping is covered elsewhere. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class WBSplitterFactoryTest {

    @Test
    fun `null userId resolves the device id for identity and the outgoing config`() {
        val harness = StoreHarness()
        var providerCalls = 0
        harness.scope.runTest {
            createSplitter(
                staticConfig = harness.config.copy(userId = null),
                deviceId = {
                    providerCalls += 1
                    DeviceId("dev-42")
                },
                logger = harness.logger,
                repository = harness.repository,
                remote = harness.remote,
            )
            harness.idle()

            assertEquals(1, providerCalls)
            assertEquals("dev-42", harness.remote.configs.single().userId)
            assertEquals("dev-42", harness.dao.metadata.keys.single().userId)
        }
    }

    @Test
    fun `explicit userId is used verbatim and the device id is never resolved`() {
        val harness = StoreHarness()
        var providerCalls = 0
        harness.scope.runTest {
            createSplitter(
                staticConfig = harness.config.copy(userId = "explicit-user"),
                deviceId = {
                    providerCalls += 1
                    DeviceId("dev-42")
                },
                logger = harness.logger,
                repository = harness.repository,
                remote = harness.remote,
            )
            harness.idle()

            assertEquals(0, providerCalls)
            assertEquals("explicit-user", harness.remote.configs.single().userId)
            assertEquals("explicit-user", harness.dao.metadata.keys.single().userId)
        }
    }

    @Test
    fun `explicit blank userId fails before the device id is resolved`() {
        val harness = StoreHarness()
        var providerCalls = 0
        val error = assertFailsWith<SplitterConfigException> {
            createSplitter(
                staticConfig = harness.config.copy(userId = " "),
                deviceId = {
                    providerCalls += 1
                    DeviceId("dev-42")
                },
                logger = harness.logger,
                repository = harness.repository,
                remote = harness.remote,
            )
        }

        assertEquals(ConfigError.USER_ID_BLANK, error.error)
        assertEquals(0, providerCalls)
    }

    @Test
    fun `invalid static config fails before the device id is resolved`() {
        val harness = StoreHarness()
        var providerCalls = 0
        val error = assertFailsWith<SplitterConfigException> {
            createSplitter(
                staticConfig = harness.config.copy(apiKey = "", userId = null),
                deviceId = {
                    providerCalls += 1
                    DeviceId("dev-42")
                },
                logger = harness.logger,
                repository = harness.repository,
                remote = harness.remote,
            )
        }

        assertEquals(ConfigError.API_KEY_BLANK, error.error)
        assertEquals(0, providerCalls)
    }
}
