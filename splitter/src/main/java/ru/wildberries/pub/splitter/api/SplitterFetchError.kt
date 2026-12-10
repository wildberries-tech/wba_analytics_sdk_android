package ru.wildberries.pub.splitter.api

/** A failed splitter fetch attempt; carried by [SplitterFetchResult.Failure]. */
public sealed interface SplitterFetchError {

    /** 401: the server rejected the api key. */
    public data object Unauthorized : SplitterFetchError

    /** Any other non-2xx; [code] is the status. */
    public data class Http(public val code: Int) : SplitterFetchError

    /** The body is empty or not the v2 payload. */
    public data object InvalidResponse : SplitterFetchError

    /** IO error or timeout. */
    public data object Network : SplitterFetchError
}
