package ru.wildberries.pub.splitter.impl.data

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test
import ru.wildberries.pub.splitter.impl.NoOpSplitterLogger
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import java.util.concurrent.TimeUnit

internal class SplitterConnectionPoolInjectionTest {

    @Test
    fun `injected pool is shared as is and null keeps the SDK default`() {
        val pool = ConnectionPool(5, 5, TimeUnit.SECONDS)
        val first = SplitterRemoteDataSource(NoOpSplitterLogger(), connectionPool = pool)
        val second = SplitterRemoteDataSource(NoOpSplitterLogger(), connectionPool = pool)
        assertSame(pool, first.client.connectionPool)
        assertSame(first.client.connectionPool, second.client.connectionPool)
        assertClientTimeouts(first.client)
        assertEquals(0, pool.connectionCount())

        val default = SplitterRemoteDataSource(NoOpSplitterLogger())
        assertNotSame(pool, default.client.connectionPool)
        assertEquals(0, default.client.connectionPool.connectionCount())
        assertClientTimeouts(default.client)
    }

    private fun assertClientTimeouts(client: OkHttpClient) {
        assertEquals(40_000, client.connectTimeoutMillis)
        assertEquals(15_000, client.readTimeoutMillis)
        assertEquals(15_000, client.writeTimeoutMillis)
    }
}
