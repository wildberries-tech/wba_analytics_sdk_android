package ru.wildberries.pub.splitter.api

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

public interface WBSplitter {

    /** `null` when the type is absent. */
    public suspend fun getProperties(type: String): Map<String, String>?

    /** `null` when the key is absent. */
    public suspend fun getProperty(type: String, key: String): String?

    /** Empty map when the type is absent. */
    public fun observePropertiesForType(type: String): Flow<Map<String, String>>

    public fun observeProperties(): Flow<Map<String, Map<String, String>>>

    /** `null` when the key is absent. */
    public fun observeProperty(type: String, key: String): Flow<String?>

    /**
     * Per-identity fetch state; the initial value is [SplitterFetchState.Idle].
     *
     * A new collector receives the current value (replay). Each started attempt emits one
     * [SplitterFetchState.Loading] followed by one [SplitterFetchState.Done] with the same attempt id,
     * covering the factory's first fetch as well. Outcomes, including repeated identical failures,
     * are never conflated because the attempt id is part of the value.
     */
    public fun observeFetchState(): StateFlow<SplitterFetchState>

    /**
     * Starts a properties fetch unless one is already in flight for this identity and returns its
     * attempt id.
     *
     * Attempts are monotonic per identity, start at 1 and increase by exactly one per started fetch.
     * Concurrent calls for the same identity join the in-flight attempt and return the same id
     * without issuing another request or incrementing the counter. The returned id can be compared
     * with [SplitterFetchState.Loading.attempt] / [SplitterFetchState.Done.attempt] to correlate this
     * call. Never throws: the outcome is delivered through [observeFetchState] as a
     * [SplitterFetchState.Done].
     */
    public fun requestPropertiesFetch(): Long
}
