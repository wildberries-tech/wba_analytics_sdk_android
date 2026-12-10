package ru.wildberries.pub.analytics.send

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.wildberries.pub.analytics.LogLevel
import ru.wildberries.pub.analytics.LogStrategy
import ru.wildberries.pub.analytics.NoOpWBAnalytics2Logger
import ru.wildberries.pub.analytics.TestTransactionRunner
import ru.wildberries.pub.analytics.WBAnalytics2Logger
import ru.wildberries.pub.analytics.WBAnalytics2LoggerImpl
import ru.wildberries.pub.analytics.api.BatchModel
import ru.wildberries.pub.analytics.batch.BatchRepositoryImpl
import ru.wildberries.pub.analytics.config.ConfigRepositoryImpl
import ru.wildberries.pub.analytics.data.InMemoryEventsRepository
import ru.wildberries.pub.analytics.db.InMemorySentInfoDao
import ru.wildberries.pub.analytics.diagnostics.DiagnosticMarker
import ru.wildberries.pub.analytics.diagnostics.DiagnosticsReporter
import ru.wildberries.pub.analytics.diagnostics.QueueEvictionReporter
import ru.wildberries.pub.analytics.device.MetadataCollector
import ru.wildberries.pub.analytics.domain.ApiData
import ru.wildberries.pub.analytics.testEndpointRouter
import ru.wildberries.pub.analytics.testMetaInfo
import ru.wildberries.pub.analytics.transport.CustomHeadersRepositoryImpl
import ru.wildberries.pub.analytics.transport.Transport
import ru.wildberries.pub.analytics.utils.EventsFactory
import ru.wildberries.pub.analytics.wbAnalytics2CustomLogger

/**
 * Regression for the single logging boundary: a host logger throwing from any channel must degrade
 * to logcat and never reach the send loop, where the exception would look like a transport failure
 * (false fallback, `SEND_FAILED`, eviction) or restart the loop forever.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class ThrowingHostLoggerSendTest {

    @After
    fun tearDown() {
        wbAnalytics2CustomLogger = null
    }

    @Test
    fun throwingHostLoggerDoesNotChangeSendOutcome() = runTest {
        val healthy = runScenario(NoOpWBAnalytics2Logger)

        wbAnalytics2CustomLogger = ThrowingHostLogger()
        val throwing = runScenario(WBAnalytics2LoggerImpl())

        // Event names carry a process-wide counter, so only the delivery outcome is comparable.
        throwing shouldHaveSize healthy.size
        healthy shouldHaveSize 3
    }

    private suspend fun runScenario(log: WBAnalytics2Logger): List<String> {
        val apiData = ApiData("apiUrl", "apiKey")
        val eventsRepository = InMemoryEventsRepository()
        eventsRepository.addEvents(
            EventsFactory.createEntities(count = 3, apiUrl = apiData.apiUrl, apiKey = apiData.apiKey),
        )
        val configRepository = ConfigRepositoryImpl()
        val sentBatch = slot<BatchModel>()
        val sentEvents = mutableListOf<String>()
        val transport = mockk<Transport> {
            coEvery { send<BatchModel>(any(), capture(sentBatch), any(), any()) } answers {
                sentEvents += sentBatch.captured.events.map { it.name }
                200
            }
        }
        configRepository.updateConfig { copy(transport = transport) }
        val batchRepository = spyk(
            BatchRepositoryImpl(
                metadataCollector = mockk<MetadataCollector> {
                    coEvery { collect(any()) } returns testMetaInfo()
                },
                sentInfoDao = InMemorySentInfoDao(),
                eventsRepository = eventsRepository,
                transactionRunner = TestTransactionRunner(),
                log = log,
            ),
        )
        val diagnostics = mockk<DiagnosticsReporter>(relaxed = true)
        val subject = SendAllAnalyticEventsOperation(
            eventsRepository = eventsRepository,
            batchRepository = batchRepository,
            configRepository = configRepository,
            log = log,
            customHeadersRepository = CustomHeadersRepositoryImpl(),
            queueEvictionReporter = mockk<QueueEvictionReporter>(relaxed = true),
            diagnostics = diagnostics,
            endpointRouter = testEndpointRouter(),
        )

        subject.execute()

        coVerify(exactly = 1) { batchRepository.batchSent(any()) }
        coVerify(exactly = 0) { batchRepository.dropBatch(any()) }
        verify(exactly = 0) {
            diagnostics.report(
                marker = DiagnosticMarker.SEND_FAILED,
                message = any(),
                attributesProvider = any(),
                throwable = any(),
            )
        }
        eventsRepository.getFirstEventApiDataOrNull() shouldBe null
        return sentEvents
    }

    /** Host logger that fails on every channel but advertises DEBUG so the SDK actually calls it. */
    private class ThrowingHostLogger : WBAnalytics2Logger {
        override val logStrategy: LogStrategy = LogStrategy(LogLevel.DEBUG)

        override fun logDebug(message: String): Unit = error("host logDebug")

        override fun logInfo(message: String): Unit = error("host logInfo")

        override fun logWarn(message: String): Unit = error("host logWarn")

        override fun logException(e: Exception): Unit = error("host logException")

        override fun logError(e: Error, details: Map<String, String>): Unit =
            error("host logError")

        override fun logFatal(e: Error, details: Map<String, String>): Unit =
            error("host logFatal")
    }
}
