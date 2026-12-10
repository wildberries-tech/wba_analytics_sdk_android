package ru.wildberries.pub.analytics.sdk.demo.splitter

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import ru.wildberries.pub.splitter.api.ConfigError
import ru.wildberries.pub.splitter.api.SplitterConfigException
import ru.wildberries.pub.splitter.api.SplitterFetchState
import ru.wildberries.pub.splitter.api.WBSplitter
import ru.wildberries.pub.splitter.api.WBSplitterConfig

internal const val EMPTY_GROUPS = "Групп нет"

internal const val KEY_CHECK_EMPTY = "—"

internal const val DEFAULT_CHECK_TYPE = "common"
internal const val DEFAULT_CHECK_KEY = "ab_sdk"

private const val STATUS_READY = "Инстанс готов"
private const val ERROR_CONFIG_INVALID = "Некорректная конфигурация splitter"

internal const val SPLITTER_STAGE_URL: String = "https://analytics-splitter-stage.wb.ru/v2/result"

internal const val DEFAULT_APP_VERSION: String = "7.4.3000"

class SplitterViewModel(
    private val createSplitter: (WBSplitterConfig) -> WBSplitter,
    initialState: SplitterUiState = SplitterUiState(),
    private val formStore: SplitterFormStore = SplitterFormStore.NoOp,
    deviceId: String = "",
) : ViewModel() {

    private val _state = MutableStateFlow(initialState)
    val state: StateFlow<SplitterUiState> = _state.asStateFlow()

    private var splitter: WBSplitter? = null
    private var propertiesJob: Job? = null
    private var fetchStateJob: Job? = null

    init {
        _state.update { it.copy(deviceId = deviceId) }
        restoreForm()
        createInstance()
    }

    fun onApiKey(value: String) = updateConfig { it.copy(apiKey = value) }

    fun onFetchUrl(value: String) = updateConfig { it.copy(fetchUrl = value) }

    fun onUserId(value: String) = updateConfig { it.copy(userId = value) }

    fun onWbUserId(value: String) = updateConfig { it.copy(wbUserId = value) }

    fun onAppVersion(value: String) = updateConfig { it.copy(appVersion = value) }

    fun onCheckType(value: String) = updateForm { it.copy(checkType = value) }

    fun onCheckKey(value: String) = updateForm { it.copy(checkKey = value) }

    private fun updateForm(transform: (SplitterUiState) -> SplitterUiState) {
        _state.update { transform(it).copy(keyCheckResult = null) }
    }

    /**
     * Config edits invalidate both the instance that produced the config error and the mirrored
     * fetch outcome, so stale error text and the previous identity's state are cleared at once.
     */
    private fun updateConfig(transform: (SplitterUiState) -> SplitterUiState) {
        _state.update {
            transform(it).copy(
                keyCheckResult = null,
                error = null,
                fetchState = SplitterFetchState.Idle,
            )
        }
    }

    private fun restoreForm() {
        val saved = formStore.load() ?: return
        _state.update {
            it.copy(
                apiKey = saved.apiKey,
                fetchUrl = saved.fetchUrl,
                userId = saved.userId,
                wbUserId = saved.wbUserId,
                appVersion = saved.appVersion,
            )
        }
    }

    fun onCheckProperty() {
        val instance = splitter ?: return
        val state = _state.value
        val type = state.checkType.trim()
        val key = state.checkKey.trim()
        viewModelScope.launch {
            val value = instance.getProperty(type, key)
            _state.update { it.copy(keyCheckResult = renderKeyCheck(key, value)) }
        }
    }

    fun onRecreateInstance() {
        createInstance()
    }

    private fun createInstance() {
        val form = _state.value
        val instance = runCatching { createSplitter(form.toConfig()) }
            .onFailure {
                splitter = null
                propertiesJob?.cancel()
                fetchStateJob?.cancel()
                _state.update { state ->
                    state.copy(isCreated = false, fetchState = SplitterFetchState.Idle)
                }
                report(it)
            }
            .getOrNull() ?: return
        propertiesJob?.cancel()
        fetchStateJob?.cancel()
        splitter = instance
        formStore.save(form.toSnapshot())
        _state.update {
            it.copy(
                isCreated = true,
                status = STATUS_READY,
                error = null,
                fetchState = SplitterFetchState.Idle,
                propertiesJson = EMPTY_GROUPS,
                keyCheckResult = null,
            )
        }
        startObservation(instance)
    }

    /** Kicks off the shared fetch; the collected state flow reports Loading/Done, no optimistic UI. */
    fun onRequestFetch() {
        splitter?.requestPropertiesFetch()
    }

    private fun startObservation(instance: WBSplitter) {
        propertiesJob = viewModelScope.launch {
            instance.observeProperties()
                .catch { report(it) }
                .collect { all -> _state.update { it.copy(propertiesJson = all.toPrettyJson()) } }
        }
        fetchStateJob = viewModelScope.launch {
            // Repository state flow is the single source of truth. The attempt id keeps repeated
            // identical outcomes distinct, so the value is mirrored verbatim (no filtering).
            instance.observeFetchState().collect { fetch ->
                _state.update { it.copy(fetchState = fetch) }
            }
        }
    }

    private fun report(error: Throwable) {
        val message = when (error) {
            is SplitterConfigException -> error.error.toRuText()
            else -> ERROR_CONFIG_INVALID
        }
        _state.update { it.copy(error = message, status = null) }
    }
}

internal fun ConfigError.toRuText(): String = when (this) {
    ConfigError.API_KEY_BLANK -> "API-ключ не заполнен"
    ConfigError.API_KEY_UNSAFE -> "API-ключ: только латиница, цифры, точка, дефис, подчёркивание"
    ConfigError.USER_ID_BLANK -> "User ID не заполнен"
    ConfigError.USER_ID_UNSAFE -> "User ID: только печатные ASCII-символы"
    ConfigError.WB_USER_ID_UNSAFE -> "WB User ID: только печатные ASCII-символы"
    ConfigError.APP_VERSION_UNSAFE -> "App Version: только печатные ASCII-символы"
    ConfigError.FETCH_URL_INVALID -> "URL должен быть абсолютным HTTPS-адресом"
    ConfigError.FETCH_URL_WRONG_PATH -> "URL должен заканчиваться на /v2/result"
}

private fun SplitterUiState.toConfig(): WBSplitterConfig = WBSplitterConfig(
    apiKey = apiKey.trim(),
    fetchUrl = fetchUrl.trim(),
    userId = userId.trim().ifEmpty { null },
    wbUserId = wbUserId.trim().ifEmpty { null },
    appVersion = appVersion.trim().ifEmpty { null },
)

private fun SplitterUiState.toSnapshot(): SplitterFormSnapshot = SplitterFormSnapshot(
    apiKey = apiKey.trim(),
    fetchUrl = fetchUrl.trim(),
    userId = userId.trim(),
    wbUserId = wbUserId.trim(),
    appVersion = appVersion.trim(),
)

internal fun Map<String, Map<String, String>>.toPrettyJson(): String =
    if (isEmpty()) EMPTY_GROUPS else PRETTY_JSON.encodeToString(this)

@OptIn(ExperimentalSerializationApi::class)
private val PRETTY_JSON: Json = Json {
    prettyPrint = true
    prettyPrintIndent = "  "
}

internal fun renderKeyCheck(key: String, value: String?): String =
    "$key: ${value?.let { "\"$it\"" } ?: "null"}"
