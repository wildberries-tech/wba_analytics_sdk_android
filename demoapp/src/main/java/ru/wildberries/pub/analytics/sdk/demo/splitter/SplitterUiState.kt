package ru.wildberries.pub.analytics.sdk.demo.splitter

import ru.wildberries.pub.splitter.api.SplitterFetchState

data class SplitterUiState(
    val apiKey: String = "",
    val fetchUrl: String = SPLITTER_STAGE_URL,
    val userId: String = "",
    val wbUserId: String = "",
    val appVersion: String = DEFAULT_APP_VERSION,
    /** Resolved SDK device id shown as a read-only hint; empty until wired by the container. */
    val deviceId: String = "",
    val isCreated: Boolean = false,
    val propertiesJson: String = EMPTY_GROUPS,
    val checkType: String = DEFAULT_CHECK_TYPE,
    val checkKey: String = DEFAULT_CHECK_KEY,
    val keyCheckResult: String? = null,
    val status: String? = null,
    /** Mirrors `WBSplitter.observeFetchState()` verbatim; the UI is rendered from it. */
    val fetchState: SplitterFetchState = SplitterFetchState.Idle,
    val error: String? = null,
)
