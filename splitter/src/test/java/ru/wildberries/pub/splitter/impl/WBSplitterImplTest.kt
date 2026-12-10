package ru.wildberries.pub.splitter.impl

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import ru.wildberries.pub.splitter.*
import ru.wildberries.pub.splitter.api.SplitterFetchError
import ru.wildberries.pub.splitter.api.SplitterFetchResult
import ru.wildberries.pub.splitter.api.SplitterFetchState
import ru.wildberries.pub.splitter.impl.data.SPLITTER_CACHE_TTL_MS
import java.io.IOException
import kotlin.test.*

@ExperimentalCoroutinesApi
internal class WBSplitterImplTest {

    private val h = StoreHarness()

    @Test
    fun `create fetches only when the persisted answer is absent`(): Unit = h.scope.runTest {
        h.respond(listOf(splitterGroup("group", "flag", "on")))
        assertEquals(mapOf("flag" to "on"), h.create().getProperties("group"))
        h.expectRequests(1)

        h.seed(rows = listOf(splitterEntity("group", "flag", "cached")), fetchedAt = 0L)
        assertEquals(mapOf("flag" to "cached"), h.create().getProperties("group"))
        h.expectRequests(1)
    }

    @Test
    fun `requestPropertiesFetch refetches only after ttl`(): Unit = h.scope.runTest {
        h.respond(listOf(splitterGroup("group", "flag", "on")))
        val splitter = h.create()
        splitter.requestPropertiesFetch()
        h.idle()
        h.expectRequests(1)
        h.at(SPLITTER_CACHE_TTL_MS)
        splitter.requestPropertiesFetch()
        h.idle()
        h.expectRequests(2)
    }

    @Test
    fun `two facades of one identity join a single fetch`(): Unit = h.scope.runTest {
        h.respond(listOf(splitterGroup("group", "flag", "on")))
        val first = h.create()
        val second = h.create()
        h.expectRequests(1)
        assertEquals(mapOf("flag" to "on"), first.getProperties("group"))
        assertEquals(mapOf("flag" to "on"), second.getProperties("group"))
    }

    @Test
    fun `observes read the same Room rows`(): Unit = h.scope.runTest {
        h.respond(listOf(splitterGroup("group", "flag", "on")))
        val splitter = h.create()
        assertEquals(mapOf("group" to mapOf("flag" to "on")), splitter.observeProperties().first())
        assertEquals(mapOf("flag" to "on"), splitter.observePropertiesForType("group").first())
        assertEquals("on", splitter.observeProperty("group", "flag").first())
    }

    @Test
    fun `initial state is idle and the constructor fetch allocates attempt 1`(): Unit = h.scope.runTest {
        h.respond(listOf(splitterGroup("group", "flag", "on")))
        val splitter = WBSplitterImpl(
            h.repository,
            h.remote,
            h.config,
            h.config.resolvedIdentity(),
            NoOpSplitterLogger(),
        )
        assertEquals(SplitterFetchState.Idle, splitter.observeFetchState().value)
        // The lazy constructor job has not started yet, so this call joins attempt 1.
        assertEquals(1L, splitter.requestPropertiesFetch())
        h.idle()
        h.expectRequests(1)
        assertEquals(
            SplitterFetchState.Done(1, SplitterFetchResult.Success(true)),
            splitter.observeFetchState().value,
        )
    }

    @Test
    fun `failure is reported as done without a collector`(): Unit = h.scope.runTest {
        h.fail(IOException("timeout"))
        val splitter = h.create()
        assertEquals(
            SplitterFetchState.Done(1, SplitterFetchResult.Failure(SplitterFetchError.Network)),
            splitter.observeFetchState().value,
        )
    }

    @Test
    fun `fresh cache fetch completes with skipped result`(): Unit = h.scope.runTest {
        h.seed(rows = listOf(splitterEntity("group", "flag", "on")), fetchedAt = 0L)
        val splitter = h.create()
        h.expectRequests(0)
        assertEquals(
            SplitterFetchState.Done(1, SplitterFetchResult.SkippedFreshCache),
            splitter.observeFetchState().value,
        )
    }
}
