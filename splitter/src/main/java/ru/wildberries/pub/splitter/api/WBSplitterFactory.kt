package ru.wildberries.pub.splitter.api

import android.content.Context
import okhttp3.ConnectionPool
import ru.wildberries.pub.analytics.device.WBDeviceInfoProvider
import ru.wildberries.pub.splitter.impl.SplitterContainer
import ru.wildberries.pub.splitter.impl.createSplitter
import ru.wildberries.pub.splitter.impl.validateStatic

/**
 * Creates a facade over the process-wide splitter repository and starts a background fetch unless
 * Room already holds a fresh answer.
 *
 * Synchronous. [config] is validated first: the first failing [ConfigError] throws
 * [SplitterConfigException] with no field values. A `null` [WBSplitterConfig.userId] resolves to
 * the shared device id, which is then sent verbatim as `X-USER-ID`; an explicit blank userId fails
 * with `USER_ID_BLANK`. Fetch progress and outcomes surface via [WBSplitter.observeFetchState];
 * [WBSplitter.requestPropertiesFetch] returns the shared attempt id.
 *
 * Each call returns a new facade; facades of one identity share the process repository, fetch job,
 * Room rows and error flow. [connectionPool] is host-owned: the SDK never closes or mutates it;
 * `null` uses a private no-keep-alive pool. Timeouts: 40 s connect, 15 s read, 15 s write.
 *
 * @param context any [Context]; only its application context is retained.
 * @param config immutable splitter config; see [WBSplitterConfig].
 * @param withSystemLogs enables splitter-owned system logging.
 * @param systemLogsTag logcat tag used when [withSystemLogs] is true.
 * @param connectionPool optional host-owned OkHttp pool.
 */
public fun WBSplitter(
    context: Context,
    config: WBSplitterConfig,
    withSystemLogs: Boolean,
    systemLogsTag: String? = "WBSplitter",
    connectionPool: ConnectionPool? = null,
): WBSplitter {
    // Static checks run before any Android/Room/provider work so invalid config leaves state untouched.
    config.validateStatic()
    val container = SplitterContainer.getInstance(context)
    val log = container.logger(withSystemLogs, systemLogsTag)
    return createSplitter(
        staticConfig = config,
        deviceId = { WBDeviceInfoProvider(context).getDeviceId() },
        logger = log,
        repository = container.repository(),
        remote = container.remote(log, connectionPool),
    )
}
