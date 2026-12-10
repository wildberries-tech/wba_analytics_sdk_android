package ru.wildberries.pub.splitter.impl.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import ru.gildor.coroutines.okhttp.await
import ru.wildberries.pub.splitter.api.WBSplitterConfig
import ru.wildberries.pub.splitter.impl.SplitterLogger
import java.util.Locale
import java.util.concurrent.TimeUnit

internal const val MAX_RESPONSE_BYTES: Long = 8L * 1024 * 1024

private const val HEADER_API_KEY = "X-API-KEY"
private const val HEADER_USER_ID = "X-USER-ID"
private const val HEADER_WB_USER_ID = "X-WB-USER-ID"
private const val HEADER_USERID = "X-USERID"
private const val HEADER_APP_VERSION = "X-APP-VERSION"
private const val HEADER_SITE_LOCALE = "SITE-LOCALE"

@OptIn(ExperimentalSerializationApi::class)
internal open class SplitterRemoteDataSource(
    private val log: SplitterLogger,
    connectionPool: ConnectionPool? = null,
) {

    val client: OkHttpClient = createOkHttpClient(connectionPool)

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        isLenient = true
    }

    open suspend fun getExperiments(config: WBSplitterConfig): List<SplitterGroupDto> {
        log.logDebug { "Requesting splitter settings." }
        val request = Request.Builder()
            .url(config.fetchUrl)
            .get()
            .applySplitterHeaders(config)
            .build()
        val response = client.newCall(request).await()
        return response.use {
            when (it.code) {
                200 -> parseSuccessBody(it)
                204 -> {
                    log.logDebug { "No splitter settings for the requested api key." }
                    emptyList()
                }

                else -> throw SplitterHttpException(it.code)
            }
        }
    }

    private fun parseSuccessBody(response: Response): List<SplitterGroupDto> {
        val bytes = response.readBoundedBody()
        return try {
            json.decodeFromString<List<SplitterGroupDto>>(bytes.decodeToString())
        } catch (error: IllegalArgumentException) {
            throw SerializationException("malformed response body", error)
        }
    }

    /**
     * Reads the body under a hard cap. A known `Content-Length` over [MAX_RESPONSE_BYTES] is
     * rejected without reading; otherwise `request(cap + 1)` buffers at most cap + 1 bytes and
     * returns true when the body is that large, catching a chunked or lying length early.
     */
    private fun Response.readBoundedBody(): ByteArray {
        val body = this.body ?: throw SerializationException("empty response body")
        if (body.contentLength() > MAX_RESPONSE_BYTES || body.source().request(MAX_RESPONSE_BYTES + 1)) {
            throw SerializationException("response body exceeds $MAX_RESPONSE_BYTES bytes")
        }
        return body.bytes()
    }

    private fun Request.Builder.applySplitterHeaders(config: WBSplitterConfig): Request.Builder =
        apply {
            addHeader(HEADER_API_KEY, config.apiKey)
            // Factory resolves the nullable config value before any request is built.
            addHeader(HEADER_USER_ID, requireNotNull(config.userId) { "userId must be resolved" })
            config.wbUserId?.takeIf(String::isNotBlank)?.let { wbUserId ->
                addHeader(HEADER_WB_USER_ID, wbUserId)
                addHeader(HEADER_USERID, wbUserId)
            }
            config.appVersion?.takeIf(String::isNotBlank)?.let { addHeader(HEADER_APP_VERSION, it) }
            addHeader(HEADER_SITE_LOCALE, Locale.getDefault().language.lowercase(Locale.ROOT))
        }

    private fun createOkHttpClient(connectionPool: ConnectionPool?): OkHttpClient =
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(40, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .connectionPool(connectionPool ?: ConnectionPool(0, 1, TimeUnit.NANOSECONDS))
            .build()
}
