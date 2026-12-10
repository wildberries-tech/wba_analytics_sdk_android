package ru.wildberries.pub.splitter.impl.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import ru.wildberries.pub.splitter.api.SplitterFetchError
import ru.wildberries.pub.splitter.api.SplitterFetchResult
import ru.wildberries.pub.splitter.api.SplitterFetchState
import ru.wildberries.pub.splitter.api.WBSplitterConfig
import ru.wildberries.pub.splitter.impl.SplitterLogger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal class SplitterRepository internal constructor(
    private val dao: SplitterPropertyDao,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clock: () -> Long = System::currentTimeMillis,
) {

    private class IdentityState {
        val attempts: AtomicLong = AtomicLong(0)
        val state: MutableStateFlow<SplitterFetchState> = MutableStateFlow(SplitterFetchState.Idle)
    }

    private data class InFlight(val attempt: Long, val job: Job)

    private val states: ConcurrentHashMap<SplitterIdentity, IdentityState> = ConcurrentHashMap()

    private val inFlight: ConcurrentHashMap<SplitterIdentity, InFlight> = ConcurrentHashMap()

    private val stalePurgeStarted: AtomicBoolean = AtomicBoolean(false)

    fun stateFlow(identity: SplitterIdentity): StateFlow<SplitterFetchState> = identityState(identity).state

    private fun identityState(identity: SplitterIdentity): IdentityState =
        states.computeIfAbsent(identity) { IdentityState() }

    fun observeProperties(identity: SplitterIdentity): Flow<Map<String, Map<String, String>>> =
        dao.observeProperties(identity.apiKey, identity.userId, identity.wbUserId)
            .map { rows -> rows.toSettings() }

    suspend fun getProperties(identity: SplitterIdentity): Map<String, Map<String, String>> =
        dao.getSnapshot(identity.apiKey, identity.userId, identity.wbUserId).properties.toSettings()

    /**
     * Joins the in-flight attempt for [identity] or starts a new one and returns its attempt id.
     * The returned id is shared with every concurrent caller of the same identity.
     */
    fun requestPropertiesFetch(
        identity: SplitterIdentity,
        config: WBSplitterConfig,
        remote: SplitterRemoteDataSource,
        logger: SplitterLogger,
    ): Long {
        purgeStaleOnce(identity, logger)
        var started: Job? = null
        val attempt = synchronized(inFlight) {
            val active = inFlight[identity]
            if (active != null && !active.job.isCompleted) {
                active.attempt
            } else {
                val next = identityState(identity).attempts.incrementAndGet()
                val job = scope.launch(start = CoroutineStart.LAZY) {
                    runFetch(identity, next, config, remote, logger)
                }
                inFlight[identity] = InFlight(next, job)
                started = job
                next
            }
        }
        started?.start()
        return attempt
    }

    private suspend fun runFetch(
        identity: SplitterIdentity,
        attempt: Long,
        config: WBSplitterConfig,
        remote: SplitterRemoteDataSource,
        logger: SplitterLogger,
    ) {
        val self = currentCoroutineContext()[Job]
        val state = identityState(identity).state
        try {
            state.value = SplitterFetchState.Loading(attempt)
            val result = try {
                fetchResult(identity, config, remote, logger)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                logger.logError(error) { "Failed to fetch splitter data." }
                SplitterFetchResult.Failure(error.toPublicError())
            }
            state.value = SplitterFetchState.Done(attempt, result)
        } finally {
            synchronized(inFlight) {
                if (inFlight[identity]?.job === self) inFlight.remove(identity)
            }
        }
    }

    private suspend fun fetchResult(
        identity: SplitterIdentity,
        config: WBSplitterConfig,
        remote: SplitterRemoteDataSource,
        logger: SplitterLogger,
    ): SplitterFetchResult {
        val snapshot = dao.getSnapshot(identity.apiKey, identity.userId, identity.wbUserId)
        if (isFresh(snapshot.fetchedAt, clock())) {
            logger.logDebug { "Fetch skipped: cached data is fresh." }
            return SplitterFetchResult.SkippedFreshCache
        }
        val experiments = remote.getExperiments(config)
        val fetchedAt = clock()
        dao.replacePropertiesAndTouch(
            apiKey = identity.apiKey,
            userId = identity.userId,
            wbUserId = identity.wbUserId,
            fetchedAt = fetchedAt,
            properties = experiments.toEntities(identity),
        )
        return SplitterFetchResult.Success(refreshed = true)
    }

    private fun isFresh(fetchedAt: Long?, nowMs: Long): Boolean =
        fetchedAt != null && nowMs - fetchedAt < SPLITTER_CACHE_TTL_MS

    private fun purgeStaleOnce(identity: SplitterIdentity, logger: SplitterLogger) {
        if (!stalePurgeStarted.compareAndSet(false, true)) return
        scope.launch {
            try {
                dao.purgeStaleIdentities(
                    cutoff = clock() - SPLITTER_STALE_IDENTITY_TTL_MS,
                    activeApiKey = identity.apiKey,
                    activeUserId = identity.userId,
                    activeWbUserId = identity.wbUserId,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                logger.logError(error) { "Failed to purge stale splitter identities." }
            }
        }
    }
}

private fun Throwable.toPublicError(): SplitterFetchError = when (this) {
    is SplitterHttpException ->
        if (code == 401) SplitterFetchError.Unauthorized else SplitterFetchError.Http(code)

    is SerializationException -> SplitterFetchError.InvalidResponse
    else -> SplitterFetchError.Network
}

private fun List<SplitterPropertyEntity>.toSettings(): Map<String, Map<String, String>> =
    groupBy { it.abTestGroupType }.mapValues { (_, rows) -> rows.associate { it.key to it.value } }

private fun List<SplitterGroupDto>.toEntities(identity: SplitterIdentity): List<SplitterPropertyEntity> =
    flatMap { group ->
        group.properties.distinctBy { it.key }.map { property ->
            SplitterPropertyEntity(
                apiKey = identity.apiKey,
                userId = identity.userId,
                wbUserId = identity.wbUserId,
                abTestGroupType = group.type,
                key = property.key,
                value = property.value,
            )
        }
    }
