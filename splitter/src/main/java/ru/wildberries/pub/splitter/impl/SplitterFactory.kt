package ru.wildberries.pub.splitter.impl

import ru.wildberries.pub.analytics.device.DeviceId
import ru.wildberries.pub.splitter.api.WBSplitter
import ru.wildberries.pub.splitter.api.WBSplitterConfig
import ru.wildberries.pub.splitter.impl.data.SplitterRemoteDataSource
import ru.wildberries.pub.splitter.impl.data.SplitterRepository
import ru.wildberries.pub.splitter.impl.data.identity

/**
 * Test seam: resolves and validates without an Android Context or Room.
 *
 * [deviceId] is invoked only when [WBSplitterConfig.userId] is null, so an explicit userId (or an
 * invalid static config) never touches the device-id provider.
 */
internal fun createSplitter(
    staticConfig: WBSplitterConfig,
    deviceId: () -> DeviceId,
    logger: SplitterLogger,
    repository: SplitterRepository,
    remote: SplitterRemoteDataSource,
): WBSplitter {
    staticConfig.validateStatic()
    val resolvedUserId: String = staticConfig.userId
        ?: deviceId().id.apply { staticConfig.validateResolvedUserId(this) }
    val resolvedConfig: WBSplitterConfig = staticConfig.copy(userId = resolvedUserId)
    return WBSplitterImpl(
        repository = repository,
        remote = remote,
        config = resolvedConfig,
        identity = resolvedConfig.identity(resolvedUserId),
        logger = logger,
    )
}
