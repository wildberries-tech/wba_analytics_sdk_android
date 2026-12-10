package ru.wildberries.pub.analytics.sdk.demo.config

import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import ru.wildberries.pub.analytics.LogLevel
import ru.wildberries.pub.analytics.sdk.demo.FakeAnalyticsRepository
import ru.wildberries.pub.analytics.sdk.demo.FakeCustomLoggerSwitch
import ru.wildberries.pub.analytics.sdk.demo.MainDispatcherExtension
import ru.wildberries.pub.analytics.sdk.demo.core.LoggerConfigEvents
import ru.wildberries.pub.analytics.sdk.demo.core.SdkLogger

class SdkConfigViewModelTest {

    @JvmField
    @RegisterExtension
    val main = MainDispatcherExtension()

    private val repository = FakeAnalyticsRepository()
    private val customLoggerSwitch = FakeCustomLoggerSwitch()
    private val vm = SdkConfigViewModel(repository, SdkLogger(), customLoggerSwitch)

    @Test
    fun unchangedConfigCannotBeApplied() {
        vm.state.value.canApply shouldBe false
    }

    @Test
    fun invalidFieldBlocksApply() {
        vm.onFieldChanged(ConfigField.MAX_EVENTS_IN_CACHE, "0")

        vm.state.value.fields.getValue(ConfigField.MAX_EVENTS_IN_CACHE).isError shouldBe true
        vm.state.value.canApply shouldBe false
        vm.onApply()
        repository.sdkUpdates.shouldBeEmpty()
    }

    @Test
    fun applyCallsRepositoryOnce() {
        vm.onFieldChanged(ConfigField.MAX_EVENTS_IN_CACHE, "50")
        vm.onRetriesChanged(false)
        vm.onApply()

        val expected = FakeAnalyticsRepository.DEFAULT_SDK_CONFIG.copy(maxEventsInCache = 50, isRetryEnabled = false)
        repository.sdkUpdates.single() shouldBe expected
        vm.state.value.canApply shouldBe false
    }

    @Test
    fun nonDigitsAreDropped() {
        vm.onFieldChanged(ConfigField.MAX_EVENTS_IN_BATCH, "1a2")

        vm.state.value.fields.getValue(ConfigField.MAX_EVENTS_IN_BATCH).value shouldBe "12"
    }

    @Test
    fun everyLogLevelIsAppliedAndRestoredToDebug() {
        LogLevel.entries.forEach { level ->
            val logger = SdkLogger()
            val viewModel = SdkConfigViewModel(FakeAnalyticsRepository(), logger, FakeCustomLoggerSwitch())

            viewModel.onLogLevelChanged(level)
            viewModel.state.value.logLevel shouldBe level
            viewModel.state.value.canApply shouldBe (level != LogLevel.DEBUG)
            logger.logStrategy.logLevel shouldBe LogLevel.DEBUG

            viewModel.onApply()
            viewModel.state.value.canApply shouldBe false
            viewModel.state.value.logLevel shouldBe level
            logger.logStrategy.logLevel shouldBe level

            viewModel.onRestoreDefaults()
            viewModel.state.value.logLevel shouldBe LogLevel.DEBUG
            viewModel.state.value.canApply shouldBe false
            logger.logStrategy.logLevel shouldBe LogLevel.DEBUG
        }
    }

    @Test
    fun externalLoggerToggleAccumulatesAndAppliesOnApply() {
        vm.state.value.isExternalLoggerEnabled shouldBe true

        vm.onExternalLoggerChanged(false)

        customLoggerSwitch.calls.shouldBeEmpty()
        customLoggerSwitch.enabledFlow.value shouldBe true
        vm.state.value.isExternalLoggerEnabled shouldBe false
        vm.state.value.canApply shouldBe true

        vm.onApply()

        customLoggerSwitch.calls shouldBe listOf(false)
        customLoggerSwitch.enabledFlow.value shouldBe false
        vm.state.value.canApply shouldBe false

        vm.onExternalLoggerChanged(true)
        customLoggerSwitch.calls shouldBe listOf(false)

        vm.onApply()

        customLoggerSwitch.calls shouldBe listOf(false, true)
        vm.state.value.isExternalLoggerEnabled shouldBe true
    }

    @Test
    fun externalConfigEmissionKeepsPendingLoggerToggle() {
        val switch = FakeCustomLoggerSwitch()
        val repository = FakeAnalyticsRepository()
        val viewModel = SdkConfigViewModel(repository, SdkLogger(), switch)

        viewModel.onExternalLoggerChanged(false)
        viewModel.state.value.isExternalLoggerEnabled shouldBe false

        repository.sdkConfigFlow.value = FakeAnalyticsRepository.DEFAULT_SDK_CONFIG.copy(maxEventsInCache = 20)
        main.dispatcher.scheduler.runCurrent()

        viewModel.state.value.isExternalLoggerEnabled shouldBe false
        viewModel.state.value.fields.getValue(ConfigField.MAX_EVENTS_IN_CACHE).value shouldBe "20"
        viewModel.state.value.canApply shouldBe true
        switch.calls.shouldBeEmpty()
    }

    @Test
    fun logLevelIsIgnoredWhenExternalLoggerDisabled() {
        val logger = SdkLogger()
        val viewModel = SdkConfigViewModel(repository, logger, FakeCustomLoggerSwitch(initial = false))

        viewModel.onLogLevelChanged(LogLevel.ERROR)

        viewModel.state.value.canApply shouldBe false
        viewModel.onApply()
        logger.logStrategy.logLevel shouldBe LogLevel.DEBUG
        repository.sdkUpdates.shouldBeEmpty()
    }

    @Test
    fun applyNotifiesEffectiveLevelRefresh() {
        val events = LoggerConfigEvents()
        val viewModel = SdkConfigViewModel(FakeAnalyticsRepository(), SdkLogger(), FakeCustomLoggerSwitch(), events)
        val before = events.revisions.value

        viewModel.onExternalLoggerChanged(false)
        viewModel.onApply()

        events.revisions.value shouldBe before + 1
    }

    @Test
    fun restoreDefaultsNotifiesEffectiveLevelRefresh() {
        val events = LoggerConfigEvents()
        val viewModel = SdkConfigViewModel(FakeAnalyticsRepository(), SdkLogger(), FakeCustomLoggerSwitch(), events)
        val before = events.revisions.value

        viewModel.onRestoreDefaults()

        events.revisions.value shouldBe before + 1
    }

    @Test
    fun restoreDefaultsResetsLevelAndReEnablesLoggerAfterDisable() {
        val logger = SdkLogger()
        val switch = FakeCustomLoggerSwitch()
        val viewModel = SdkConfigViewModel(FakeAnalyticsRepository(), logger, switch)

        viewModel.onLogLevelChanged(LogLevel.ERROR)
        viewModel.onApply()
        logger.logStrategy.logLevel shouldBe LogLevel.ERROR

        viewModel.onExternalLoggerChanged(false)
        viewModel.onApply()
        switch.enabledFlow.value shouldBe false

        viewModel.onRestoreDefaults()

        switch.enabledFlow.value shouldBe true
        logger.logStrategy.logLevel shouldBe LogLevel.DEBUG
        viewModel.state.value.isExternalLoggerEnabled shouldBe true
        viewModel.state.value.logLevel shouldBe LogLevel.DEBUG
        viewModel.state.value.canApply shouldBe false
    }
}
