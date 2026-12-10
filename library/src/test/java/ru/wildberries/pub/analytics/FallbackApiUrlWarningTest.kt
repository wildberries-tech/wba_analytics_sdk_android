package ru.wildberries.pub.analytics

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.string.shouldContain
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import ru.wildberries.pub.analytics.domain.ApiData
import ru.wildberries.pub.analytics.send.fallback.EndpointFallback
import ru.wildberries.pub.analytics.utils.LegacyTestLogger
import ru.wildberries.pub.analytics.utils.TestLogger

/**
 * `Util.kt` reports a rejected [fallbackApiUrl][WBAnalytics2] through the lazy `logWarn` overload,
 * so a disabled logger emits nothing while the registration still gets rejected.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
internal class FallbackApiUrlWarningTest {

    private val created = mutableListOf<WBAnalytics2>()

    @After
    fun tearDown() {
        created.forEach { it.finish() }
        wbAnalytics2CustomLogger = null
    }

    @Test
    fun invalidFallbackUrlIsRejectedWithoutWarningWhenLegacyLoggerDisabled() {
        val hostLogger = LegacyTestLogger(enabled = false)
        wbAnalytics2CustomLogger = hostLogger

        createSdk(apiKey = "fallback-off", fallbackApiUrl = "not-a-url")

        hostLogger.warns.shouldBeEmpty()
        fallbackIsNotRegistered("fallback-off")
    }

    @Test
    fun invalidFallbackUrlIsRejectedWithoutWarningWhenLoggerAtOffLevel() {
        val hostLogger = TestLogger(logLevel = LogLevel.OFF)
        wbAnalytics2CustomLogger = hostLogger

        createSdk(apiKey = "fallback-off-level", fallbackApiUrl = "http://insecure.example.com/m/batch")

        hostLogger.warns.shouldBeEmpty()
        fallbackIsNotRegistered("fallback-off-level")
    }

    @Test
    fun invalidFallbackUrlWarnsWhenLoggerEnabled() {
        val hostLogger = TestLogger(logLevel = LogLevel.DEBUG)
        wbAnalytics2CustomLogger = hostLogger

        createSdk(apiKey = "fallback-on", fallbackApiUrl = "not-a-url")

        hostLogger.warns shouldHaveSize 1
        hostLogger.warns.single() shouldContain "fallbackApiUrl=not-a-url is ignored"
        fallbackIsNotRegistered("fallback-on")
    }

    private fun createSdk(apiKey: String, fallbackApiUrl: String?): WBAnalytics2 =
        WBAnalytics2(
            context = ApplicationProvider.getApplicationContext(),
            apiKey = apiKey,
            enableAutomaticEvents = false,
            fallbackApiUrl = fallbackApiUrl,
        ).also { created += it }

    private fun fallbackIsNotRegistered(apiKey: String) {
        val endpointFallback = WBAnalytics2ServiceLocator
            .getInstance(ApplicationProvider.getApplicationContext())
            .get<EndpointFallback>()

        endpointFallback
            .fallbackUrlOrNull(ApiData(apiUrl = "https://a.wb.ru/m/batch", apiKey = apiKey))
            .shouldBeNull()
    }
}
