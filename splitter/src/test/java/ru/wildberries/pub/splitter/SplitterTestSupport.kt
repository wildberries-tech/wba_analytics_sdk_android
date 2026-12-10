package ru.wildberries.pub.splitter

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import ru.wildberries.pub.splitter.api.SplitterFetchState
import ru.wildberries.pub.splitter.api.WBSplitter
import ru.wildberries.pub.splitter.api.WBSplitterConfig
import ru.wildberries.pub.splitter.impl.NoOpSplitterLogger
import ru.wildberries.pub.splitter.impl.SplitterLogger
import ru.wildberries.pub.splitter.impl.WBSplitterImpl
import ru.wildberries.pub.splitter.impl.data.SplitterFetchMetadataEntity
import ru.wildberries.pub.splitter.impl.data.SplitterGroupDto
import ru.wildberries.pub.splitter.impl.data.SplitterIdentity
import ru.wildberries.pub.splitter.impl.data.SplitterPropertyDao
import ru.wildberries.pub.splitter.impl.data.SplitterPropertyDto
import ru.wildberries.pub.splitter.impl.data.SplitterPropertyEntity
import ru.wildberries.pub.splitter.impl.data.SplitterRemoteDataSource
import ru.wildberries.pub.splitter.impl.data.SplitterRepository
import ru.wildberries.pub.splitter.impl.data.identity
import java.util.Locale
import kotlin.test.assertEquals

internal const val TEST_FETCH_URL: String = "https://splitter.wb.ru/v2/result"

internal fun testConfig(
    apiKey: String = "k1",
    fetchUrl: String = TEST_FETCH_URL,
    userId: String? = "user-1",
    wbUserId: String? = null,
    appVersion: String? = null,
): WBSplitterConfig = WBSplitterConfig(
    apiKey = apiKey,
    fetchUrl = fetchUrl,
    userId = userId,
    wbUserId = wbUserId,
    appVersion = appVersion,
)

internal fun splitterGroup(type: String, key: String, value: String): SplitterGroupDto =
    SplitterGroupDto(type, listOf(SplitterPropertyDto(key, value)))

internal fun splitterEntity(
    type: String,
    key: String,
    value: String,
    apiKey: String = "k1",
    userId: String = "user-1",
    wbUserId: String = "",
): SplitterPropertyEntity = SplitterPropertyEntity(
    apiKey = apiKey,
    userId = userId,
    wbUserId = wbUserId,
    abTestGroupType = type,
    key = key,
    value = value,
)

internal fun MockWebServer.enqueueJson(body: String): Unit =
    enqueue(MockResponse().setResponseCode(200).setBody(body))

internal fun MockWebServer.enqueue(code: Int): Unit = enqueue(MockResponse().setResponseCode(code))

internal fun RecordedRequest.assertRequestHeaders(config: WBSplitterConfig, resolvedUserId: String) {
    assertEquals(config.apiKey, getHeader("X-API-KEY"))
    assertEquals(resolvedUserId, getHeader("X-USER-ID"))
    val wbUserId = config.wbUserId?.takeIf(String::isNotBlank)
    assertEquals(wbUserId, getHeader("X-WB-USER-ID"))
    assertEquals(wbUserId, getHeader("X-USERID"))
    assertEquals(config.appVersion?.takeIf(String::isNotBlank), getHeader("X-APP-VERSION"))
    assertEquals(Locale.getDefault().language.lowercase(Locale.ROOT), getHeader("SITE-LOCALE"))
}

internal class RecordingSplitterLogger : SplitterLogger {
    val errors = mutableListOf<Pair<Throwable, String>>()
    val debugs = mutableListOf<String>()

    override fun logDebug(message: () -> String) {
        debugs += message()
    }

    override fun logError(throwable: Throwable, message: () -> String) {
        errors += throwable to message()
    }
}

internal class FakeRemoteDataSource : SplitterRemoteDataSource(NoOpSplitterLogger()) {
    var handler: suspend (Int) -> List<SplitterGroupDto> = { emptyList() }
    var calls: Int = 0
        private set
    val configs: MutableList<WBSplitterConfig> = mutableListOf()

    override suspend fun getExperiments(config: WBSplitterConfig): List<SplitterGroupDto> {
        configs += config
        return handler(++calls)
    }
}

internal data class FakeRowKey(val apiKey: String, val userId: String, val wbUserId: String)

/** In-memory DAO; the @Transaction defaults run on top of the overridden primitives. */
internal class FakeLocalDataSource : SplitterPropertyDao {
    val rows = mutableMapOf<FakeRowKey, List<SplitterPropertyEntity>>()
    val metadata = mutableMapOf<FakeRowKey, Long>()
    var writeFailure: Throwable? = null
    var purgeFailure: Throwable? = null
    var purgeCalls: Int = 0
        private set

    private fun key(apiKey: String, userId: String, wbUserId: String) = FakeRowKey(apiKey, userId, wbUserId)

    override suspend fun getProperties(apiKey: String, userId: String, wbUserId: String): List<SplitterPropertyEntity> =
        rows[key(apiKey, userId, wbUserId)].orEmpty()

    override suspend fun insertProperties(properties: List<SplitterPropertyEntity>) {
        writeFailure?.let { throw it }
        properties.groupBy { key(it.apiKey, it.userId, it.wbUserId) }.forEach { (rowKey, items) ->
            rows[rowKey] = items
        }
    }

    override suspend fun deleteProperties(apiKey: String, userId: String, wbUserId: String) {
        rows.remove(key(apiKey, userId, wbUserId))
    }

    override suspend fun getFetchMetadata(
        apiKey: String,
        userId: String,
        wbUserId: String,
    ): SplitterFetchMetadataEntity? = metadata[key(apiKey, userId, wbUserId)]
        ?.let { SplitterFetchMetadataEntity(apiKey = apiKey, userId = userId, wbUserId = wbUserId, fetchedAt = it) }

    override suspend fun upsertFetchMetadata(metadata: SplitterFetchMetadataEntity) {
        this.metadata[key(metadata.apiKey, metadata.userId, metadata.wbUserId)] = metadata.fetchedAt
    }

    override suspend fun deleteFetchMetadata(apiKey: String, userId: String, wbUserId: String) {
        metadata.remove(key(apiKey, userId, wbUserId))
    }

    override fun observeProperties(apiKey: String, userId: String, wbUserId: String): Flow<List<SplitterPropertyEntity>> =
        MutableStateFlow(rows[key(apiKey, userId, wbUserId)].orEmpty())

    override suspend fun getStaleIdentities(
        cutoff: Long,
        apiKey: String,
        userId: String,
        wbUserId: String,
    ): List<SplitterFetchMetadataEntity> {
        purgeCalls += 1
        purgeFailure?.let { throw it }
        val active = key(apiKey, userId, wbUserId)
        return metadata
            .filter { (rowKey, fetchedAt) -> rowKey != active && fetchedAt < cutoff }
            .map { (rowKey, fetchedAt) ->
                SplitterFetchMetadataEntity(
                    apiKey = rowKey.apiKey,
                    userId = rowKey.userId,
                    wbUserId = rowKey.wbUserId,
                    fetchedAt = fetchedAt,
                )
            }
    }
}

internal val WBSplitterConfig.rowKey: FakeRowKey
    get() = FakeRowKey(apiKey, requireNotNull(userId), wbUserId?.takeIf { it.isNotBlank() } ?: "")

/** Identity of a test config that already carries an explicit (resolved) userId. */
internal fun WBSplitterConfig.resolvedIdentity(): SplitterIdentity =
    identity(requireNotNull(userId) { "test config userId must be resolved" })

@ExperimentalCoroutinesApi
internal class StoreHarness {
    val logger = RecordingSplitterLogger()
    val dao = FakeLocalDataSource()
    val remote = FakeRemoteDataSource()
    val scope = TestScope(StandardTestDispatcher())
    val config = testConfig()

    private var nowMs: Long = 0L

    val repository: SplitterRepository = newRepository()

    fun newRepository(): SplitterRepository = SplitterRepository(dao = dao, scope = scope, clock = { nowMs })

    fun at(ms: Long) {
        nowMs = ms
    }

    fun idle(): Unit = scope.advanceUntilIdle()

    fun fetch(config: WBSplitterConfig = this.config): Long {
        val attempt = repository.requestPropertiesFetch(config.resolvedIdentity(), config, remote, logger)
        idle()
        return attempt
    }

    fun create(config: WBSplitterConfig = this.config): WBSplitter {
        val splitter = WBSplitterImpl(repository, remote, config, config.resolvedIdentity(), NoOpSplitterLogger())
        idle()
        return splitter
    }

    fun seed(
        rows: List<SplitterPropertyEntity> = emptyList(),
        fetchedAt: Long? = null,
        config: WBSplitterConfig = this.config,
    ) {
        dao.rows[config.rowKey] = rows
        if (fetchedAt != null) dao.metadata[config.rowKey] = fetchedAt
    }

    fun respond(groups: List<SplitterGroupDto>) {
        remote.handler = { groups }
    }

    fun fail(error: Throwable) {
        remote.handler = { throw error }
    }

    fun expectRequests(count: Int): Unit = assertEquals(count, remote.calls)

    fun fetchState(identity: SplitterIdentity = config.resolvedIdentity()): SplitterFetchState =
        repository.stateFlow(identity).value

    fun lastDone(identity: SplitterIdentity = config.resolvedIdentity()): SplitterFetchState.Done? =
        fetchState(identity) as? SplitterFetchState.Done

    fun assertCached(value: String, type: String = "group", identity: SplitterIdentity = config.resolvedIdentity()) {
        val rows = dao.rows[FakeRowKey(identity.apiKey, identity.userId, identity.wbUserId)].orEmpty()
        assertEquals(
            mapOf("flag" to value),
            rows.filter { it.abTestGroupType == type }.associate { it.key to it.value },
        )
    }
}
