package ru.wildberries.pub.splitter.impl.data

import ru.wildberries.pub.splitter.api.WBSplitterConfig

internal data class SplitterIdentity(
    val apiKey: String,
    val userId: String,
    val wbUserId: String,
)

internal fun WBSplitterConfig.identity(resolvedUserId: String): SplitterIdentity = SplitterIdentity(
    apiKey = apiKey,
    userId = resolvedUserId,
    wbUserId = wbUserId?.takeIf { it.isNotBlank() } ?: "",
)
