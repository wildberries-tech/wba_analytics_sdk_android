package ru.wildberries.pub.splitter.impl.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import ru.wildberries.pub.splitter.*
import ru.wildberries.pub.splitter.api.SplitterFetchError
import ru.wildberries.pub.splitter.api.SplitterFetchResult
import ru.wildberries.pub.splitter.api.SplitterFetchState
import ru.wildberries.pub.splitter.api.WBSplitterConfig
import ru.wildberries.pub.splitter.impl.NoOpSplitterLogger
import java.io.IOException
import java.util.Locale
import kotlin.test.*

@ExperimentalCoroutinesApi
internal class SplitterRepositoryTest {
    private val h = StoreHarness()
    private val ttl = SPLITTER_CACHE_TTL_MS

    private lateinit var server: MockWebServer
    private lateinit var wire: SplitterRemoteDataSource

    @BeforeEach
    fun setUp() {
        server = MockWebServer()
        server.start()
        wire = SplitterRemoteDataSource(NoOpSplitterLogger())
    }

    @AfterEach
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `fetch writes rows and the fetch timestamp`(): Unit = h.scope.runTest {
        h.respond(listOf(splitterGroup("group", "flag", "on")))
        h.fetch()
        h.expectRequests(1)
        h.assertCached("on")
        assertEquals(0L, h.dao.metadata[h.config.rowKey])
        assertEquals(SplitterFetchState.Done(1, SplitterFetchResult.Success(true)), h.lastDone())
    }

    @Test
    fun `ttl gates the network`(): Unit = h.scope.runTest {
        h.respond(listOf(splitterGroup("group", "flag", "on")))
        h.fetch()
        h.fetch()
        h.expectRequests(1)
        h.at(ttl)
        h.respond(listOf(splitterGroup("group", "flag", "next")))
        h.fetch()
        h.expectRequests(2)
        h.assertCached("next")
    }

    @Test
    fun `204 replaces the previous cache with a fresh empty answer`(): Unit = h.scope.runTest {
        h.respond(listOf(splitterGroup("group", "flag", "on")))
        h.fetch()
        h.at(ttl)
        h.respond(emptyList())
        h.fetch()
        assertNull(h.dao.rows[h.config.rowKey]?.firstOrNull())
        assertEquals(ttl, h.dao.metadata[h.config.rowKey])
        assertNull(h.repository.getProperties(h.config.resolvedIdentity())["group"])
    }

    @Test
    fun `failure keeps the cache and does not extend ttl`(): Unit = h.scope.runTest {
        h.respond(listOf(splitterGroup("group", "flag", "on")))
        h.fetch()
        h.at(ttl)
        h.fail(IOException("timeout"))
        h.fetch()
        assertEquals("on", h.dao.rows.getValue(h.config.rowKey).single().value)
        assertEquals(0L, h.dao.metadata[h.config.rowKey])
        assertEquals(
            SplitterFetchState.Done(2, SplitterFetchResult.Failure(SplitterFetchError.Network)),
            h.lastDone(),
        )
    }

    @Test
    fun `fresh cache completes with skipped result and no request`(): Unit = h.scope.runTest {
        h.seed(rows = listOf(splitterEntity("group", "flag", "on")), fetchedAt = 0L)
        h.respond(listOf(splitterGroup("group", "flag", "other")))
        val states = collectStates()
        assertEquals(1L, h.fetch())
        h.expectRequests(0)
        assertEquals("on", h.dao.rows.getValue(h.config.rowKey).single().value)
        assertEquals(
            listOf(
                SplitterFetchState.Idle,
                SplitterFetchState.Loading(1),
                SplitterFetchState.Done(1, SplitterFetchResult.SkippedFreshCache),
            ),
            states,
        )
    }

    @Test
    fun `identical consecutive failures are both delivered`(): Unit = h.scope.runTest {
        h.fail(SplitterHttpException(401))
        val states = collectStates()
        h.fetch()
        h.fetch()
        assertEquals(
            listOf(
                SplitterFetchState.Idle,
                SplitterFetchState.Loading(1),
                SplitterFetchState.Done(1, SplitterFetchResult.Failure(SplitterFetchError.Unauthorized)),
                SplitterFetchState.Loading(2),
                SplitterFetchState.Done(2, SplitterFetchResult.Failure(SplitterFetchError.Unauthorized)),
            ),
            states,
        )
    }

    @Test
    fun `failures map to the public type and success is reported`(): Unit = h.scope.runTest {
        listOf(
            SplitterHttpException(401) to SplitterFetchError.Unauthorized,
            SplitterHttpException(500) to SplitterFetchError.Http(500),
            SerializationException("bad") to SplitterFetchError.InvalidResponse,
            IllegalStateException("boom") to SplitterFetchError.Network,
        ).forEach { (failure, expected) ->
            h.fail(failure)
            h.fetch()
            assertEquals(SplitterFetchResult.Failure(expected), h.lastDone()?.result)
            h.dao.metadata.remove(h.config.rowKey)
        }
        h.respond(emptyList())
        h.fetch()
        assertEquals(SplitterFetchResult.Success(true), h.lastDone()?.result)
    }

    @Test
    fun `concurrent fetches of one identity join one attempt and one request`(): Unit = h.scope.runTest {
        val gate = CompletableDeferred<Unit>()
        h.remote.handler = {
            gate.await()
            listOf(splitterGroup("group", "flag", "on"))
        }
        val first = h.repository.requestPropertiesFetch(h.config.resolvedIdentity(), h.config, h.remote, h.logger)
        h.scope.testScheduler.runCurrent()
        val second = h.repository.requestPropertiesFetch(h.config.resolvedIdentity(), h.config, h.remote, h.logger)
        h.scope.testScheduler.runCurrent()
        assertEquals(first, second)
        h.expectRequests(1)
        gate.complete(Unit)
        h.idle()
        assertEquals(SplitterFetchState.Done(first, SplitterFetchResult.Success(true)), h.lastDone())
        // Slot was released by the finished job, so a stale refetch starts a new attempt.
        h.at(ttl)
        val third = h.repository.requestPropertiesFetch(h.config.resolvedIdentity(), h.config, h.remote, h.logger)
        h.scope.testScheduler.runCurrent()
        assertTrue(third > first)
        h.expectRequests(2)
        gate.complete(Unit)
        h.idle()
    }

    @Test
    fun `mapping keeps groups apart and takes the first duplicate key`(): Unit = h.scope.runTest {
        val other = h.config.copy(userId = "user-2")
        h.respond(
            listOf(
                SplitterGroupDto(
                    "group",
                    listOf(SplitterPropertyDto("flag", "one"), SplitterPropertyDto("flag", "two")),
                ),
                SplitterGroupDto("empty", emptyList()),
            ),
        )
        h.repository.requestPropertiesFetch(h.config.resolvedIdentity(), h.config, h.remote, h.logger)
        h.repository.requestPropertiesFetch(other.resolvedIdentity(), other, h.remote, h.logger)
        h.idle()
        h.expectRequests(2)
        h.assertCached("one")
        val mapped = h.repository.getProperties(h.config.resolvedIdentity())
        assertNull(mapped["empty"])
        assertNotNull(h.dao.rows[other.rowKey])
    }

    @Test
    fun `purge drops stale identities and runs once`(): Unit = h.scope.runTest {
        val day = 24L * 60 * 60 * 1_000
        h.at(40 * day)
        val stale = h.config.copy(userId = "purged-8")
        h.seed(rows = listOf(splitterEntity("group", "flag", "a", userId = "purged-8")), fetchedAt = 40 * day - 8 * day, config = stale)
        h.seed(rows = listOf(splitterEntity("group", "flag", "b")), fetchedAt = 40 * day - 8 * day)
        h.respond(emptyList())
        h.fetch()
        assertNull(h.dao.rows[stale.rowKey])
        assertNull(h.dao.metadata[stale.rowKey])
        assertEquals(1, h.dao.purgeCalls)
        h.fetch(h.config.copy(userId = "user-2"))
        assertEquals(1, h.dao.purgeCalls)
    }

    @Test
    fun `purge failure does not break the fetch`(): Unit = h.scope.runTest {
        h.dao.purgeFailure = IOException("disk full")
        h.respond(listOf(splitterGroup("group", "flag", "on")))
        h.fetch()
        h.assertCached("on")
        assertEquals(1, h.logger.errors.size)
    }

    @Test
    fun `observe properties emits mapped rows`(): Unit = h.scope.runTest {
        h.respond(listOf(splitterGroup("group", "flag", "on")))
        h.fetch()
        assertEquals(
            mapOf("group" to mapOf("flag" to "on")),
            h.repository.observeProperties(h.config.resolvedIdentity()).first(),
        )
    }

    @Test
    fun `headers follow the config and deprecated ones are never sent`(): Unit = runTest {
        val config = wireConfig(wbUserId = "wb-1", appVersion = "7.4.8000")
        server.enqueueJson("[]")
        wire.getExperiments(config)
        val request = server.takeRequest()
        request.assertRequestHeaders(config, resolvedUserId = "user-1")
        assertEquals(listOf("k1"), request.headers.values("X-API-KEY"))
        assertEquals("/v2/result", request.path)
        assertNull(request.getHeader("X-CLIENT-ID"))
        assertNull(request.getHeader("Wb-AppVersion"))

        val bare = wireConfig()
        server.enqueueJson("[]")
        wire.getExperiments(bare)
        server.takeRequest().assertRequestHeaders(bare, resolvedUserId = "user-1")
    }

    @Test
    fun `SITE-LOCALE is the lowercase language and never the country`(): Unit = runTest {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale("ru", "BY"))
            server.enqueueJson("[]")
            wire.getExperiments(wireConfig())
            assertEquals("ru", server.takeRequest().getHeader("SITE-LOCALE"))
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test
    fun `flat v2 array is parsed and unknown fields are ignored`(): Unit = runTest {
        listOf(
            """[{"type":"group","properties":[{"key":"flag","value":"on"}]}]""" to Triple("group", "flag", "on"),
            """[{"type":"common","extra":1,"properties":[{"key":"ab_sdk","value":"eleven","x":2}]}]""" to
                Triple("common", "ab_sdk", "eleven"),
        ).forEach { (body, expected) ->
            server.enqueueJson(body)
            val group = wire.getExperiments(wireConfig()).single()
            assertEquals(expected.first, group.type)
            assertEquals(expected.second, group.properties.single().key)
            assertEquals(expected.third, group.properties.single().value)
        }
    }

    @Test
    fun `body over the cap is rejected`(): Unit = runTest {
        server.enqueueJson(bodyOfSize(MAX_RESPONSE_BYTES + 1))
        assertFailsWith<SerializationException> { wire.getExperiments(wireConfig()) }

        server.enqueue(
            MockResponse().setResponseCode(200).setChunkedBody(bodyOfSize(MAX_RESPONSE_BYTES + 1), 4096),
        )
        assertFailsWith<SerializationException> { wire.getExperiments(wireConfig()) }
    }

    @Test
    fun `body of exactly the cap parses`(): Unit = runTest {
        server.enqueueJson(bodyOfSize(MAX_RESPONSE_BYTES))
        val group = wire.getExperiments(wireConfig()).single()
        assertEquals("t", group.type)
    }

    @Test
    fun `empty 200 body is reported as InvalidResponse`(): Unit = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody(""))
        assertFailsWith<SerializationException> { wire.getExperiments(wireConfig()) }
    }

    @Test
    fun `malformed body fails as SerializationException`(): Unit = runTest {
        listOf("", "{not json", "null", """{"api_key":"k1","property_list":[]}""").forEach { body ->
            server.enqueueJson(body)
            assertFailsWith<SerializationException> { wire.getExperiments(wireConfig()) }
        }
    }

    @Test
    fun `non-success status is exposed as SplitterHttpException`(): Unit = runTest {
        listOf(400, 401, 500).forEach { code ->
            server.enqueue(code)
            val error = assertFailsWith<SplitterHttpException> { wire.getExperiments(wireConfig()) }
            assertEquals(code, error.code)
        }
    }

    @Test
    fun `redirect is not followed and is surfaced as Http(302)`(): Unit = runTest {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/v2/result2")))
        server.enqueueJson("[]")
        val error = assertFailsWith<SplitterHttpException> { wire.getExperiments(wireConfig()) }
        assertEquals(302, error.code)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `non ascii header value is rejected before the request is sent`(): Unit = runTest {
        assertFailsWith<IllegalArgumentException> {
            wire.getExperiments(wireConfig().copy(userId = "пользователь"))
        }
        assertEquals(0, server.requestCount)
    }

    /** Live list of states emitted for the harness identity; collector lives in backgroundScope. */
    private fun TestScope.collectStates(): List<SplitterFetchState> {
        val states = mutableListOf<SplitterFetchState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            h.repository.stateFlow(h.config.resolvedIdentity()).collect { states += it }
        }
        return states
    }

    /** Valid flat v2 JSON padded to exactly [size] bytes (ASCII). */
    private fun bodyOfSize(size: Long): String {
        val quote = '"'
        val prefix = """[{"type":"t","properties":[{"key":"k","value":$quote"""
        val suffix = """$quote}]}]"""
        return prefix + "a".repeat((size - prefix.length - suffix.length).toInt()) + suffix
    }

    private fun wireConfig(
        wbUserId: String? = null,
        appVersion: String? = null,
        fetchUrl: String = server.url("/v2/result").toString(),
    ): WBSplitterConfig = testConfig(
        apiKey = "k1",
        fetchUrl = fetchUrl,
        userId = "user-1",
        wbUserId = wbUserId,
        appVersion = appVersion,
    )
}
