package ru.wildberries.pub.analytics.sdk.demo.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import ru.wildberries.pub.analytics.WBAnalytics2Logger
import ru.wildberries.pub.analytics.WBAnalytics2ServiceLocator
import ru.wildberries.pub.analytics.device.WBDeviceInfoProvider
import ru.wildberries.pub.analytics.sdk.demo.core.LogEntry
import ru.wildberries.pub.analytics.sdk.demo.core.LoggerConfigEvents
import ru.wildberries.pub.analytics.sdk.demo.core.RequestLog
import ru.wildberries.pub.analytics.sdk.demo.core.RequestRecord
import ru.wildberries.pub.analytics.sdk.demo.core.SdkLogger
import ru.wildberries.pub.analytics.sdk.demo.events.BackgroundStateProviderImpl
import ru.wildberries.pub.analytics.sdk.demo.events.PeriodicEventSender
import ru.wildberries.pub.analytics.sdk.demo.qa.PendingRunStore
import ru.wildberries.pub.analytics.sdk.demo.qa.PrefsKeyValueStore
import ru.wildberries.pub.analytics.sdk.demo.qa.ProcessRestarter
import ru.wildberries.pub.analytics.sdk.demo.qa.QaSuite
import ru.wildberries.pub.analytics.sdk.demo.qa.ResultStore
import ru.wildberries.pub.analytics.sdk.demo.qa.RunActions
import ru.wildberries.pub.analytics.sdk.demo.qa.RunTracker
import ru.wildberries.pub.analytics.sdk.demo.qa.Verdict
import ru.wildberries.pub.analytics.sdk.demo.qa.fallback.FallbackScenario
import ru.wildberries.pub.analytics.sdk.demo.qa.fallback.FallbackSession
import ru.wildberries.pub.analytics.sdk.demo.qa.fallback.evaluateFallbackVerdict
import ru.wildberries.pub.analytics.sdk.demo.qa.loss.LossController
import ru.wildberries.pub.analytics.sdk.demo.qa.loss.LossScenario
import ru.wildberries.pub.analytics.sdk.demo.qa.loss.evaluateLossVerdict
import ru.wildberries.pub.analytics.sdk.demo.sdk.AnalyticsRepository
import ru.wildberries.pub.analytics.sdk.demo.sdk.AnalyticsRepositoryImpl
import ru.wildberries.pub.analytics.sdk.demo.sdk.QueueStats
import ru.wildberries.pub.analytics.sdk.demo.sdk.SdkCustomLoggerSwitch
import ru.wildberries.pub.analytics.sdk.demo.sdk.SdkDatabaseInspector
import ru.wildberries.pub.analytics.sdk.demo.sdk.pollQueue
import ru.wildberries.pub.analytics.sdk.demo.splitter.PrefsSplitterFormStore
import ru.wildberries.pub.analytics.sdk.demo.splitter.SplitterFormStore
import ru.wildberries.pub.splitter.api.WBSplitter
import ru.wildberries.pub.splitter.api.WBSplitterConfig

/** Зависимости, которые живут дольше экрана. */
class AppContainer(private val application: Application) {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Demo in-app log journal that also implements [WBAnalytics2Logger] for the custom-logger switch. */
    val customLogger = SdkLogger()
    val customLoggerSwitch = SdkCustomLoggerSwitch(customLogger)
    /** Shared refresh signal: config apply/restore on one screen invalidates the effective level on another. */
    val loggerConfigEvents = LoggerConfigEvents()
    /** Default SDK logger from the service locator. */
    val defaultLogger: WBAnalytics2Logger by lazy { WBAnalytics2ServiceLocator.getInstance(application).get() }
    val requestLog = RequestLog()
    val database = SdkDatabaseInspector(application)
    val repository: AnalyticsRepository by lazy { AnalyticsRepositoryImpl(application, requestLog) }

    val queueStats: StateFlow<QueueStats?> = pollQueue(
        QUEUE_POLL_MILLIS,
        database::readStats
    ).stateIn(appScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    val results = ResultStore(PrefsKeyValueStore(application, RESULTS_PREFS))
    private val pendingRuns = PendingRunStore(PrefsKeyValueStore(application, PENDING_PREFS))
    private val restarter = ProcessRestarter(application, pendingRuns)

    val fallback = FallbackSession(
        repository = { repository },
        database = database,
        restarter = restarter,
        tracker = tracker(QaSuite.FALLBACK) { scenario, entries, requests, elapsed ->
            evaluateFallbackVerdict(FallbackScenario.valueOf(scenario).expectation, entries, requests, elapsed)
        },
        scope = appScope,
    )

    val loss = LossController(
        repository = { repository },
        closeDatabase = database::closeSdkDatabase,
        queueStats = queueStats,
        restart = restarter::restart,
        tracker = tracker(QaSuite.LOSS) { scenario, entries, _, elapsed ->
            evaluateLossVerdict(LossScenario.valueOf(scenario), entries, elapsed)
        },
        scope = appScope,
    )

    val periodicEventSender by lazy { PeriodicEventSender({ repository }, BackgroundStateProviderImpl(), appScope) }

    val splitterFormStore: SplitterFormStore = PrefsSplitterFormStore(application)

    /** Resolved SDK device id; read-only QA hint, backed by the provider's cached prefs read. */
    val deviceId: String by lazy { WBDeviceInfoProvider(application).getDeviceId().id }

    fun createSplitter(config: WBSplitterConfig): WBSplitter =
        WBSplitter(application, config, withSystemLogs = true)

    /** Продолжает прогон после перезапуска процесса; возвращает набор, на экран которого нужно вернуться. */
    fun resumePending(): QaSuite? {
        val run = pendingRuns.take() ?: return null
        when (run.suite) {
            QaSuite.FALLBACK -> fallback.resume(run.scenario)
            QaSuite.LOSS -> loss.resume(run.scenario)
        }
        return run.suite
    }

    fun tracker(suite: QaSuite): RunTracker = when (suite) {
        QaSuite.FALLBACK -> fallback.tracker
        QaSuite.LOSS -> loss.tracker
    }

    fun runActions(suite: QaSuite): RunActions = when (suite) {
        QaSuite.FALLBACK -> RunActions(fallback::sendMore, fallback::rerun, fallback::aliases)
        QaSuite.LOSS -> RunActions(loss::sendMore, loss::rerun) { emptyMap() }
    }

    val suiteSizes = mapOf(QaSuite.FALLBACK to FallbackScenario.entries.size, QaSuite.LOSS to LossScenario.entries.size)

    private fun tracker(
        suite: QaSuite,
        evaluate: (String, List<LogEntry>, List<RequestRecord>, Long) -> Verdict,
    ) = RunTracker(suite, customLogger.entries, requestLog.requests, results, appScope, evaluate = evaluate)
}

private const val RESULTS_PREFS = "qa_results"
private const val PENDING_PREFS = "qa_pending"
private const val QUEUE_POLL_MILLIS = 1_000L
private const val STOP_TIMEOUT_MILLIS = 5_000L
