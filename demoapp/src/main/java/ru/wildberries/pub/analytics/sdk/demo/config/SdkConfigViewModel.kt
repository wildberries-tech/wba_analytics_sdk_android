package ru.wildberries.pub.analytics.sdk.demo.config

import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import ru.wildberries.pub.analytics.LogLevel
import ru.wildberries.pub.analytics.sdk.demo.R
import ru.wildberries.pub.analytics.sdk.demo.core.DEFAULT_DEMO_LOG_LEVEL
import ru.wildberries.pub.analytics.sdk.demo.core.DEMO_LOG_TAG
import ru.wildberries.pub.analytics.sdk.demo.core.LoggerConfigEvents
import ru.wildberries.pub.analytics.sdk.demo.core.SdkLogger
import ru.wildberries.pub.analytics.sdk.demo.sdk.AnalyticsRepository
import ru.wildberries.pub.analytics.sdk.demo.sdk.AnalyticsSdkConfig
import ru.wildberries.pub.analytics.sdk.demo.sdk.CustomLoggerSwitch

/** Конфиг SDK: правки копятся в форме и применяются только кнопкой. */
class SdkConfigViewModel(
    private val repository: AnalyticsRepository,
    private val logger: SdkLogger,
    private val customLoggerSwitch: CustomLoggerSwitch,
    private val configEvents: LoggerConfigEvents = LoggerConfigEvents(),
) : ViewModel() {

    private var applied: AnalyticsSdkConfig? = repository.sdkConfig
    private val _state = MutableStateFlow(applied.toUiState(logger.logStrategy.logLevel, customLoggerSwitch.enabledFlow.value))
    val state: StateFlow<SdkConfigUiState> = _state.asStateFlow()

    init {
        repository.sdkConfigFlow
            .onEach { config ->
                if (config == applied) return@onEach
                val current = _state.value
                val isUntouched = !current.hasPendingFormEdits()
                applied = config
                val base = if (isUntouched) {
                    config.toUiState(logger.logStrategy.logLevel, current.isExternalLoggerEnabled)
                } else {
                    current
                }
                _state.value = base.withApplyState()
            }
            .launchIn(viewModelScope)
    }

    fun onFieldChanged(field: ConfigField, value: String) {
        val digits = value.filter(Char::isDigit).take(MAX_DIGITS)
        val isError = digits.toIntOrNull()?.let { it !in field.range } ?: true
        update { it.copy(fields = it.fields + (field to FieldState(digits, isError))) }
    }

    fun onRetriesChanged(enabled: Boolean) = update { it.copy(isRetryEnabled = enabled) }

    fun onLogLevelChanged(level: LogLevel) = update { it.copy(logLevel = level) }

    fun onExternalLoggerChanged(enabled: Boolean) = update { it.copy(isExternalLoggerEnabled = enabled) }

    fun onApply() {
        val current = _state.value
        if (!current.canApply) return
        val config = current.toConfig() ?: return
        val configChanged = config != applied
        if (configChanged) {
            val result = repository.updateSdkConfig(config)
            result.onFailure { e ->
                Log.e(DEMO_LOG_TAG, "Failed to update config", e)
                update { it.copy(message = R.string.error_config_update_failed) }
                return
            }
            applied = config
        }
        if (current.isExternalLoggerEnabled != customLoggerSwitch.enabledFlow.value) {
            customLoggerSwitch.setEnabled(current.isExternalLoggerEnabled)
        }
        if (current.isExternalLoggerEnabled) {
            logger.setLogLevel(current.logLevel)
        }
        configEvents.notifyChanged()
        update { it.copy(message = R.string.config_applied) }
    }

    fun onRestoreDefaults() {
        repository.resetToDefaults()
        applied = repository.sdkConfig
        logger.setLogLevel(DEFAULT_DEMO_LOG_LEVEL)
        customLoggerSwitch.setEnabled(true)
        configEvents.notifyChanged()
        _state.value = applied.toUiState(DEFAULT_DEMO_LOG_LEVEL, isExternalLoggerEnabled = true).withApplyState()
    }

    fun onMessageShown() = _state.update { it.copy(message = null) }

    private fun update(block: (SdkConfigUiState) -> SdkConfigUiState) = _state.update { block(it).withApplyState() }

    /** Dirty rule shared by the external-emission path and the form-update path. */
    private fun SdkConfigUiState.hasPendingChanges(): Boolean =
        hasPendingFormEdits() || isExternalLoggerEnabled != customLoggerSwitch.enabledFlow.value

    /** Form edits only: fields differ from the applied config, or the level differs while it is editable. */
    private fun SdkConfigUiState.hasPendingFormEdits(): Boolean =
        toConfig() != applied || (isExternalLoggerEnabled && logLevel != logger.logStrategy.logLevel)

    private fun SdkConfigUiState.withApplyState(): SdkConfigUiState =
        copy(canApply = fields.values.none(FieldState::isError) && hasPendingChanges())
}

data class SdkConfigUiState(
    val isAvailable: Boolean,
    val fields: Map<ConfigField, FieldState> = emptyMap(),
    val isRetryEnabled: Boolean = true,
    val isExternalLoggerEnabled: Boolean = true,
    val logLevel: LogLevel = DEFAULT_DEMO_LOG_LEVEL,
    val canApply: Boolean = false,
    @StringRes val message: Int? = null,
)

data class FieldState(
    val value: String,
    val isError: Boolean = false,
)

enum class ConfigField(@StringRes val label: Int, val range: IntRange) {
    MAX_EVENTS_IN_BATCH(R.string.label_max_events_in_batch, InputValidator.MIN_BATCH_EVENTS..InputValidator.MAX_BATCH_EVENTS),
    MAX_BATCH_SIZE(R.string.label_max_batch_size, InputValidator.MIN_BATCH_SIZE_BYTES..InputValidator.MAX_BATCH_SIZE_BYTES),
    DELAY_BETWEEN_BATCHES(R.string.label_delay_between_batches, InputValidator.MIN_DELAY_SECONDS..InputValidator.MAX_DELAY_SECONDS),
    DELAY_BETWEEN_OPERATIONS(R.string.label_delay_between_ops, InputValidator.MIN_DELAY_SECONDS..InputValidator.MAX_DELAY_SECONDS),
    INITIAL_DELAY(R.string.label_initial_delay, InputValidator.MIN_DELAY_SECONDS..InputValidator.MAX_DELAY_SECONDS),
    MAX_EVENTS_IN_CACHE(R.string.label_max_events_in_cache, InputValidator.MIN_CACHE_EVENTS..InputValidator.MAX_CACHE_EVENTS),
}

private fun AnalyticsSdkConfig?.toUiState(
    logLevel: LogLevel,
    isExternalLoggerEnabled: Boolean,
): SdkConfigUiState {
    if (this == null) {
        return SdkConfigUiState(isAvailable = false, isExternalLoggerEnabled = isExternalLoggerEnabled, logLevel = logLevel)
    }
    val values = mapOf(
        ConfigField.MAX_EVENTS_IN_BATCH to maxEventsInBatch,
        ConfigField.MAX_BATCH_SIZE to maxBatchSizeInBytes,
        ConfigField.DELAY_BETWEEN_BATCHES to delayBetweenBatchesSeconds,
        ConfigField.DELAY_BETWEEN_OPERATIONS to delayBetweenOperationsSeconds,
        ConfigField.INITIAL_DELAY to initialDelaySeconds,
        ConfigField.MAX_EVENTS_IN_CACHE to maxEventsInCache,
    )
    return SdkConfigUiState(
        isAvailable = true,
        fields = values.mapValues { (_, value) -> FieldState(value.toString()) },
        isRetryEnabled = isRetryEnabled,
        isExternalLoggerEnabled = isExternalLoggerEnabled,
        logLevel = logLevel,
    )
}

private fun SdkConfigUiState.toConfig(): AnalyticsSdkConfig? {
    fun value(field: ConfigField) = fields[field]?.value?.toIntOrNull()
    return AnalyticsSdkConfig(
        maxEventsInBatch = value(ConfigField.MAX_EVENTS_IN_BATCH) ?: return null,
        maxBatchSizeInBytes = value(ConfigField.MAX_BATCH_SIZE) ?: return null,
        delayBetweenBatchesSeconds = value(ConfigField.DELAY_BETWEEN_BATCHES) ?: return null,
        delayBetweenOperationsSeconds = value(ConfigField.DELAY_BETWEEN_OPERATIONS) ?: return null,
        initialDelaySeconds = value(ConfigField.INITIAL_DELAY) ?: return null,
        maxEventsInCache = value(ConfigField.MAX_EVENTS_IN_CACHE) ?: return null,
        isRetryEnabled = isRetryEnabled,
    )
}

private const val MAX_DIGITS = 9
