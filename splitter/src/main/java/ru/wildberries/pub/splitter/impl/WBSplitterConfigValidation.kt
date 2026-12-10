package ru.wildberries.pub.splitter.impl

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import ru.wildberries.pub.splitter.api.ConfigError
import ru.wildberries.pub.splitter.api.SplitterConfigException
import ru.wildberries.pub.splitter.api.WBSplitterConfig

private const val V2_RESULT_PATH = "/v2/result"

private val API_KEY_PATTERN: Regex = Regex("^[A-Za-z0-9._-]+$")

/**
 * Phase 1: checks that do not need the device-id provider. An explicit [WBSplitterConfig.userId]
 * is validated here; `null` is resolved and checked later with [validateResolvedUserId].
 */
internal fun WBSplitterConfig.validateStatic() {
    if (apiKey.isBlank()) throw SplitterConfigException(ConfigError.API_KEY_BLANK)
    if (!API_KEY_PATTERN.matches(apiKey)) throw SplitterConfigException(ConfigError.API_KEY_UNSAFE)
    userId?.let { value ->
        if (value.isBlank()) throw SplitterConfigException(ConfigError.USER_ID_BLANK)
        if (!value.isHeaderSafe()) throw SplitterConfigException(ConfigError.USER_ID_UNSAFE)
    }
    if (!wbUserId.isNullOrBlank() && !wbUserId.isHeaderSafe()) {
        throw SplitterConfigException(ConfigError.WB_USER_ID_UNSAFE)
    }
    if (!appVersion.isNullOrBlank() && !appVersion.isHeaderSafe()) {
        throw SplitterConfigException(ConfigError.APP_VERSION_UNSAFE)
    }
    val url = fetchUrl.toHttpUrlOrNull() ?: throw SplitterConfigException(ConfigError.FETCH_URL_INVALID)
    if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty()) {
        throw SplitterConfigException(ConfigError.FETCH_URL_INVALID)
    }
    if (!url.encodedPath.removeSuffix("/").endsWith(V2_RESULT_PATH)) {
        throw SplitterConfigException(ConfigError.FETCH_URL_WRONG_PATH)
    }
}

/** Phase 2: the resolved userId (device id when config.userId was null) must be wire-safe. */
internal fun WBSplitterConfig.validateResolvedUserId(value: String) {
    if (value.isBlank()) throw SplitterConfigException(ConfigError.USER_ID_BLANK)
    if (!value.isHeaderSafe()) throw SplitterConfigException(ConfigError.USER_ID_UNSAFE)
}

private fun String.isHeaderSafe(): Boolean = all { it.code in HEADER_SAFE_RANGE }

private val HEADER_SAFE_RANGE: IntRange = 0x20..0x7E
