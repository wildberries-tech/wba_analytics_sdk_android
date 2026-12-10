package ru.wildberries.pub.splitter.api

/**
 * Fetch state of one splitter identity.
 *
 * The state flow starts at [Idle]. Every started attempt emits exactly one [Loading], then exactly
 * one [Done] carrying the same [attempt] id. Because the attempt id is embedded in both values,
 * consecutive states never compare equal when attempts differ, so repeated identical outcomes are
 * not lost to flow conflation. A new collector receives the current value (replay).
 */
public sealed interface SplitterFetchState {

    /** No attempt has started or completed for this identity yet. */
    public data object Idle : SplitterFetchState

    /** Shared attempt [attempt] started; emitted once per attempt. */
    public data class Loading(public val attempt: Long) : SplitterFetchState

    /** Attempt [attempt] completed with [result]. */
    public data class Done(
        public val attempt: Long,
        public val result: SplitterFetchResult,
    ) : SplitterFetchState
}
