package ru.wildberries.pub.splitter.impl

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import ru.wildberries.pub.splitter.api.SplitterFetchState
import ru.wildberries.pub.splitter.api.WBSplitter
import ru.wildberries.pub.splitter.api.WBSplitterConfig
import ru.wildberries.pub.splitter.impl.data.SplitterIdentity
import ru.wildberries.pub.splitter.impl.data.SplitterRemoteDataSource
import ru.wildberries.pub.splitter.impl.data.SplitterRepository

internal class WBSplitterImpl internal constructor(
    private val repository: SplitterRepository,
    private val remote: SplitterRemoteDataSource,
    private val config: WBSplitterConfig,
    private val identity: SplitterIdentity,
    private val logger: SplitterLogger,
) : WBSplitter {

    init {
        logger.logDebug { "WBSplitter initialized." }
        requestPropertiesFetch()
    }

    override suspend fun getProperties(type: String): Map<String, String>? =
        repository.getProperties(identity)[type]

    override suspend fun getProperty(type: String, key: String): String? =
        getProperties(type)?.get(key)

    override fun observePropertiesForType(type: String): Flow<Map<String, String>> =
        observeProperties().map { it[type].orEmpty() }.distinctUntilChanged()

    override fun observeProperties(): Flow<Map<String, Map<String, String>>> =
        repository.observeProperties(identity)

    override fun observeProperty(type: String, key: String): Flow<String?> =
        observeProperties().map { it[type]?.get(key) }.distinctUntilChanged()

    override fun observeFetchState(): StateFlow<SplitterFetchState> = repository.stateFlow(identity)

    override fun requestPropertiesFetch(): Long =
        repository.requestPropertiesFetch(identity, config, remote, logger)
}
