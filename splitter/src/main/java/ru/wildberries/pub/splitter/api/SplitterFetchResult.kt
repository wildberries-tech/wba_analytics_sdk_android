package ru.wildberries.pub.splitter.api

/**
 * Outcome of a single splitter fetch attempt.
 *
 * Delivered inside [SplitterFetchState.Done]; never thrown to the host.
 */
public sealed interface SplitterFetchResult {

    /** 200 or 204 applied; [refreshed] is true for both. */
    public data class Success(public val refreshed: Boolean) : SplitterFetchResult

    /** TTL fresh: network was not called. */
    public data object SkippedFreshCache : SplitterFetchResult

    /** Attempt failed; cache unchanged. */
    public data class Failure(public val error: SplitterFetchError) : SplitterFetchResult
}
