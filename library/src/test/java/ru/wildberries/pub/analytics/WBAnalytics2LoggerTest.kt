package ru.wildberries.pub.analytics

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import ru.wildberries.pub.analytics.event.EventsRepository
import ru.wildberries.pub.analytics.utils.LegacyTestLogger
import ru.wildberries.pub.analytics.utils.TestLogger
import java.time.Clock
import java.time.ZonedDateTime

@OptIn(ExperimentalCoroutinesApi::class)
internal class WBAnalytics2LoggerTest {

    @AfterEach
    fun tearDown() {
        wbAnalytics2CustomLogger = null
    }

    @Test
    fun legacyIsEnabledBridgeSuppressesChannels() {
        val disabled = LegacyTestLogger(enabled = false)

        var lambdaExecuted = false
        disabled.logDebug {
            lambdaExecuted = true
            "debug"
        }
        disabled.logWarn {
            lambdaExecuted = true
            "warn"
        }
        disabled.logError {
            lambdaExecuted = true
            error(Error("err"))
        }
        disabled.logException {
            lambdaExecuted = true
            Exception("ex")
        }
        lambdaExecuted shouldBe false
        disabled.debugs.shouldBeEmpty()
        disabled.warns.shouldBeEmpty()
        disabled.errors.shouldBeEmpty()
        disabled.exceptions.shouldBeEmpty()

        val enabled = LegacyTestLogger(enabled = true)
        enabled.logDebug("debug")
        enabled.debugs shouldBe listOf("debug")
    }

    @Test
    fun interfaceDefaultsDoNotDeriveFromLogLevel() {
        val untouched = TestLogger(LogStrategy(LogLevel.OFF))

        untouched.logStrategy.logLevel shouldBe LogLevel.OFF
        untouched.isLoggable(LogLevel.ERROR) shouldBe false
        @Suppress("DEPRECATION")
        untouched.isEnabled shouldBe false

        val levelOnly = TestLogger(logStrategy = LogStrategy(LogLevel.WARN))

        levelOnly.logStrategy.logLevel shouldBe LogLevel.WARN
        levelOnly.isLoggable(LogLevel.ERROR) shouldBe true
        levelOnly.isLoggable(LogLevel.DEBUG) shouldBe false
        @Suppress("DEPRECATION")
        levelOnly.isEnabled shouldBe false
    }

    @Test
    fun builderChannelsRunOnlyWhenEnabled() {
        val errorAtError = TestLogger(logLevel = LogLevel.ERROR)
        errorAtError.logError {
            error(Error("boom"))
            detail("k", "v")
        }
        errorAtError.errors.map { it.second } shouldBe listOf(mapOf("k" to "v"))

        val errorAtWarn = TestLogger(logLevel = LogLevel.WARN)
        errorAtWarn.logError { error(Error("boom")) }
        errorAtWarn.errors shouldHaveSize 1

        var errorAtOffRan = false
        TestLogger(logLevel = LogLevel.OFF).logError {
            errorAtOffRan = true
            error(Error("boom"))
        }
        errorAtOffRan shouldBe false

        var fatalAtFatalRan = false
        TestLogger(logLevel = LogLevel.FATAL).logFatal {
            fatalAtFatalRan = true
            error(Error("fatal"))
        }
        fatalAtFatalRan shouldBe true

        var fatalAtErrorRan = false
        TestLogger(logLevel = LogLevel.ERROR).logFatal {
            fatalAtErrorRan = true
            error(Error("fatal"))
        }
        fatalAtErrorRan shouldBe true

        var fatalAtOffRan = false
        TestLogger(logLevel = LogLevel.OFF).logFatal {
            fatalAtOffRan = true
            error(Error("fatal"))
        }
        fatalAtOffRan shouldBe false
    }

    @Test
    fun enqueueLogsEventJsonOnlyAtDebug() {
        for (level in LogLevel.entries) {
            val repository = mockk<EventsRepository>(relaxed = true)
            val logger = TestLogger(logLevel = level)
            newSubject(repository, logger).logEvent("event", mapOf("a" to "1"))

            if (level == LogLevel.DEBUG) {
                logger.debugs shouldHaveSize 1
                logger.debugs.single() shouldBe """event : {"a":"1"}"""
            } else {
                logger.debugs.shouldBeEmpty()
            }
            coVerify(exactly = 1) { repository.add(any()) }
        }
    }

    @Test
    fun implFollowsCustomLoggerLevelForEveryChannel() {
        val expected = mapOf(
            LogLevel.OFF to emptySet(),
            LogLevel.FATAL to setOf("fatal"),
            LogLevel.ERROR to setOf("error", "fatal"),
            LogLevel.WARN to setOf("warn", "exception", "error", "fatal"),
            LogLevel.INFO to setOf("info", "warn", "exception", "error", "fatal"),
            LogLevel.DEBUG to setOf("debug", "info", "warn", "exception", "error", "fatal"),
        )
        expected.size shouldBe LogLevel.entries.size

        expected.forEach { (level, delivered) ->
            val custom = TestLogger(logLevel = level)
            wbAnalytics2CustomLogger = custom
            val logger = WBAnalytics2LoggerImpl()

            logger.logStrategy.logLevel shouldBe level
            @Suppress("DEPRECATION")
            logger.isEnabled shouldBe (level != LogLevel.OFF)

            val invoked = mutableListOf<String>()
            logger.logDebug { record(invoked, "debug", "d") }
            logger.logInfo { record(invoked, "info", "i") }
            logger.logWarn { record(invoked, "warn", "w") }
            logger.logException {
                record(invoked, "exception", "")
                Exception("x")
            }
            logger.logError {
                record(invoked, "error", "")
                error(Error("e"))
            }
            logger.logFatal {
                record(invoked, "fatal", "")
                error(Error("f"))
            }

            invoked.toSet() shouldBe delivered
            val emitted = mapOf(
                "debug" to custom.debugs,
                "info" to custom.infos,
                "warn" to custom.warns,
                "exception" to custom.exceptions,
                "error" to custom.errors,
                "fatal" to custom.fatals,
            ).mapValues { it.value.size }.filterValues { it > 0 }.keys
            emitted shouldBe delivered
        }
    }

    private fun record(invoked: MutableList<String>, channel: String, message: String): String {
        invoked += channel
        return message
    }

    private fun newSubject(
        repository: EventsRepository,
        logger: WBAnalytics2Logger,
    ): WBAnalytics2Impl {
        val testScope = TestScope(UnconfinedTestDispatcher())
        val zonedDateTime = ZonedDateTime.now()
        return testWBAnalytics2Impl(
            coroutineScopeFactory = object : CoroutineScopeFactory {
                override fun create(debugName: String) = testScope
            },
            clock = Clock.fixed(zonedDateTime.toInstant(), zonedDateTime.zone),
            eventsRepository = repository,
            log = logger,
            enricherRegistry = EventEnricherRegistryImpl(log = TestLogger()),
        )
    }
}
