package ru.wildberries.pub.splitter.api

/**
 * Immutable config of one [WBSplitter].
 *
 * Validated synchronously by the [WBSplitter] factory, which throws [SplitterConfigException] with
 * the first failing [ConfigError]: [apiKey] blank -> `API_KEY_BLANK`, not `^[A-Za-z0-9._-]+$` ->
 * `API_KEY_UNSAFE`; explicit [userId] blank -> `USER_ID_BLANK`, not printable ASCII (`0x20..0x7E`) ->
 * `USER_ID_UNSAFE`; `wbUserId`/`appVersion` non-blank and not printable ASCII ->
 * `WB_USER_ID_UNSAFE`/`APP_VERSION_UNSAFE`; [fetchUrl] not absolute https or with userinfo ->
 * `FETCH_URL_INVALID`, path not `/v2/result` -> `FETCH_URL_WRONG_PATH`.
 */
public data class WBSplitterConfig(
    public val apiKey: String,
    /** Absolute https URL ending with `/v2/result`; defaults to the production endpoint, sent verbatim. */
    public val fetchUrl: String = DEFAULT_PROD_URL,
    /**
     * Sent verbatim as X-USER-ID. `null` (default) resolves to the shared device id at creation
     * time; an explicit blank value fails with `USER_ID_BLANK`.
     */
    public val userId: String? = null,
    public val wbUserId: String? = null,
    public val appVersion: String? = null,
) {

    /** Masks apiKey/userId/wbUserId so logs and crash reports never leak them. */
    public override fun toString(): String =
        "WBSplitterConfig(apiKey=***, fetchUrl=$fetchUrl, userId=***, wbUserId=${wbUserId?.let { "***" }}, appVersion=$appVersion)"
}
