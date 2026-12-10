package ru.wildberries.pub.analytics.sdk.demo.diagnostics

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import ru.wildberries.pub.analytics.LogLevel
import ru.wildberries.pub.analytics.sdk.demo.MainDispatcherExtension
import ru.wildberries.pub.analytics.sdk.demo.core.SdkLogger

@OptIn(ExperimentalCoroutinesApi::class)
class DiagnosticsViewModelTest {

    @JvmField
    @RegisterExtension
    val main = MainDispatcherExtension(UnconfinedTestDispatcher())

    private val journal = SdkLogger().apply {
        logWarn("[wba_queue_eviction] b removed=1")
        logWarn("plain")
        logWarn("[wba_send_failed] a code=500")
    }
    private val vm by lazy {
        DiagnosticsViewModel(
            journal,
            defaultLogger = SdkLogger(),
            externalLoggerEnabled = MutableStateFlow(false),
        )
    }

    @Test
    fun filtersDefaultToSdkAndCarryCounts() {
        vm.state.value.filter shouldBe DiagnosticsFilter.Sdk
        vm.state.value.items.map { it.marker } shouldBe listOf("wba_send_failed", "wba_queue_eviction")
        vm.state.value.filters shouldBe listOf(
            DiagnosticsFilter.All to 3,
            DiagnosticsFilter.Sdk to 2,
            DiagnosticsFilter.Marker("wba_queue_eviction") to 1,
            DiagnosticsFilter.Marker("wba_send_failed") to 1,
        )

        vm.onFilter(DiagnosticsFilter.Marker("wba_queue_eviction"))

        vm.state.value.items.map { it.marker } shouldBe listOf("wba_queue_eviction")
    }

    @Test
    fun probesFollowChannelMatrixForEveryLogLevel() {
        val probes = PROBE_ACTIONS.map { it.level to it.isException }

        probes.size shouldBe 6
        LogLevel.entries.forEach { logLevel ->
            val logger = SdkLogger()
            val viewModel = DiagnosticsViewModel(logger, logger, MutableStateFlow(true))
            logger.setLogLevel(logLevel)

            PROBE_ACTIONS.forEach { viewModel.onProbeLog(it.level, it.isException) }

            val expected = probes.filter { logLevel.includes(it.first) }.reversed()
            viewModel.state.value.filter shouldBe DiagnosticsFilter.All
            viewModel.state.value.items.map { it.level to it.isException } shouldBe expected
            viewModel.state.value.filters.first() shouldBe (DiagnosticsFilter.All to expected.size)
            viewModel.state.value.logLevel shouldBe logLevel
            viewModel.state.value.isExternalLoggerEnabled shouldBe true

            val fatalEntry = viewModel.state.value.items.firstOrNull { it.level == LogLevel.FATAL }
            if (expected.any { it.first == LogLevel.FATAL }) {
                val fatal = fatalEntry.shouldNotBeNull()
                fatal.text shouldBe "Probe FATAL"
                fatal.attributes shouldBe mapOf("probe" to "fatal")
            }
        }
    }

    @Test
    fun disabledExternalLoggerShowsEffectiveLevelAndProbesStayInLogcat() = runTest {
        val probes = PROBE_ACTIONS.map { it.level to it.isException }
        LogLevel.entries.forEach { platformLevel ->
            val journal = SdkLogger()
            val platform = SdkLogger().apply { setLogLevel(platformLevel) }
            val viewModel = DiagnosticsViewModel(journal, platform, MutableStateFlow(false))

            PROBE_ACTIONS.forEach { viewModel.onProbeLog(it.level, it.isException) }

            viewModel.state.value.logLevel shouldBe platformLevel
            viewModel.state.value.isExternalLoggerEnabled shouldBe false
            val expected = probes.filter { platformLevel.includes(it.first) }.reversed()
            platform.entries.first().map { it.level } shouldBe expected.map { it.first }
            viewModel.state.value.items.shouldBeEmpty()
        }
    }

    @Test
    fun refreshEffectiveLevelResamplesPlatformLevel() {
        val journal = SdkLogger()
        val platform = SdkLogger().apply { setLogLevel(LogLevel.DEBUG) }
        val viewModel = DiagnosticsViewModel(journal, platform, MutableStateFlow(false))

        viewModel.state.value.logLevel shouldBe LogLevel.DEBUG

        // Platform strategy level is not an observed flow, so the change does not reach the VM by itself.
        platform.setLogLevel(LogLevel.ERROR)
        viewModel.state.value.logLevel shouldBe LogLevel.DEBUG

        viewModel.refreshEffectiveLevel()

        viewModel.state.value.logLevel shouldBe LogLevel.ERROR
    }

    @Test
    fun externalToggleResamplesLevelFromTheActiveStrategy() {
        val enabled = MutableStateFlow(false)
        val journal = SdkLogger().apply { setLogLevel(LogLevel.INFO) }
        val platform = SdkLogger().apply { setLogLevel(LogLevel.WARN) }
        val viewModel = DiagnosticsViewModel(journal, platform, enabled)

        viewModel.state.value.logLevel shouldBe LogLevel.WARN

        enabled.value = true
        viewModel.state.value.logLevel shouldBe LogLevel.INFO

        enabled.value = false
        viewModel.state.value.logLevel shouldBe LogLevel.WARN
    }

    @Test
    fun externalLoggerToggleIsReactiveAndStartsFromTheSwitch() {
        val enabled = MutableStateFlow(false)
        val viewModel = DiagnosticsViewModel(journal, defaultLogger = SdkLogger(), externalLoggerEnabled = enabled)

        viewModel.state.value.isExternalLoggerEnabled shouldBe false

        enabled.value = true

        viewModel.state.value.isExternalLoggerEnabled shouldBe true

        enabled.value = false

        viewModel.state.value.isExternalLoggerEnabled shouldBe false
    }

    @Test
    fun toggleExpandsAndCopyListsVisibleEntries() {
        val target = vm.state.value.items.first { it.marker == "wba_send_failed" }
        vm.onToggle(target.id)

        vm.state.value.expandedIds shouldBe setOf(target.id)
        vm.copyText().lines().first().endsWith("wba_send_failed a") shouldBe true
    }
}
