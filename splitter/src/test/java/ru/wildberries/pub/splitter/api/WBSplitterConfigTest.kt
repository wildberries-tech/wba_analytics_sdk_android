package ru.wildberries.pub.splitter.api

import org.junit.jupiter.api.Test
import ru.wildberries.pub.splitter.TEST_FETCH_URL
import ru.wildberries.pub.splitter.impl.validateStatic
import ru.wildberries.pub.splitter.testConfig
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

internal class WBSplitterConfigTest {

    @Test
    fun `fetchUrl defaults to the production endpoint`() {
        assertEquals("https://splitter.wb.ru/v2/result", DEFAULT_PROD_URL)
        val config = WBSplitterConfig(apiKey = "k1", userId = "user-1")
        assertEquals(DEFAULT_PROD_URL, config.fetchUrl)
        config.validateStatic()
    }

    @Test
    fun `accepted configs pass validation`() {
        listOf(
            testConfig(),
            testConfig(userId = null),
            testConfig(fetchUrl = "https://splitter.wb.ru/v2/result/"),
            testConfig(wbUserId = "42", appVersion = "7.4.8000"),
            testConfig(wbUserId = " ", appVersion = " "),
        ).forEach { it.validateStatic() }
    }

    @Test
    fun `blank apiKey fails with API_KEY_BLANK and leaks no value`() {
        val error = assertError(ConfigError.API_KEY_BLANK, testConfig(apiKey = " ", userId = "secret-user"))
        assertEquals("Invalid WBSplitterConfig: API_KEY_BLANK", error.message)
        assertFalse(error.message.orEmpty().contains("secret-user"))
    }

    @Test
    fun `blank userId fails with USER_ID_BLANK`() {
        listOf("", " ", " \n").forEach { userId ->
            assertError(ConfigError.USER_ID_BLANK, testConfig(userId = userId))
        }
    }

    @Test
    fun `unsafe userId fails with USER_ID_UNSAFE`() {
        listOf("a\nb", "user-ü", "user\u007F", "user\t1").forEach { userId ->
            assertError(ConfigError.USER_ID_UNSAFE, testConfig(userId = userId))
        }
    }

    @Test
    fun `unsafe optional headers fail`() {
        assertError(ConfigError.WB_USER_ID_UNSAFE, testConfig(wbUserId = "wb-ü"))
        assertError(ConfigError.WB_USER_ID_UNSAFE, testConfig(wbUserId = "42\t"))
        assertError(ConfigError.APP_VERSION_UNSAFE, testConfig(appVersion = "7.4ü"))
        assertError(ConfigError.APP_VERSION_UNSAFE, testConfig(appVersion = "7.4\n8000"))
    }

    @Test
    fun `blank and null optional headers pass`() {
        listOf(null, "", " ").forEach { blank -> testConfig(wbUserId = blank, appVersion = blank).validateStatic() }
    }

    @Test
    fun `invalid fetchUrl fails with FETCH_URL_INVALID`() {
        listOf("", "host", "/relative").forEach { url ->
            assertError(ConfigError.FETCH_URL_INVALID, testConfig(fetchUrl = url))
        }
    }

    @Test
    fun `non-https fetchUrl fails with FETCH_URL_INVALID`() {
        listOf(
            "http://h/v2/result",
            "ftp://h/v2/result",
            "ws://h/v2/result",
            "https://user:pass@h/v2/result",
        ).forEach { url -> assertError(ConfigError.FETCH_URL_INVALID, testConfig(fetchUrl = url)) }
    }

    @Test
    fun `non-v2 path fails with FETCH_URL_WRONG_PATH`() {
        listOf("https://h/v3/result", "https://h/experiments/result").forEach { url ->
            assertError(ConfigError.FETCH_URL_WRONG_PATH, testConfig(fetchUrl = url))
        }
    }

    @Test
    fun `the first failing check wins and short-circuits`() {
        assertError(ConfigError.API_KEY_BLANK, testConfig(apiKey = "", userId = "user\n1", fetchUrl = "host"))
    }

    @Test
    fun `unsafe apiKey fails with API_KEY_UNSAFE`() {
        listOf("a b", "k1,k2", "ключ", "k/1", "k\n1").forEach { apiKey ->
            val error = assertError(ConfigError.API_KEY_UNSAFE, testConfig(apiKey = apiKey))
            assertFalse(error.message.orEmpty().contains(apiKey.trim()))
        }
    }

    @Test
    fun `ConfigError ordinals are stable and API_KEY_UNSAFE is second`() {
        assertEquals(ConfigError.API_KEY_BLANK, ConfigError.entries[0])
        assertEquals(ConfigError.API_KEY_UNSAFE, ConfigError.entries[1])
        assertEquals(ConfigError.FETCH_URL_WRONG_PATH, ConfigError.entries.last())
    }

    @Test
    fun `toString masks apiKey and userId and keeps wbUserId null visible`() {
        val text = testConfig(
            apiKey = "secret-key",
            userId = "secret-user",
            wbUserId = null,
            appVersion = "7.4.8000",
        ).toString()
        assertFalse(text.contains("secret-key"))
        assertFalse(text.contains("secret-user"))
        assertTrue(text.contains("apiKey=***"))
        assertTrue(text.contains("userId=***"))
        assertTrue(text.contains("wbUserId=null"))
        assertTrue(text.contains("fetchUrl=$TEST_FETCH_URL"))
        assertTrue(text.contains("appVersion=7.4.8000"))
    }

    @Test
    fun `toString masks a non-null wbUserId`() {
        val text = testConfig(wbUserId = "secret-wb").toString()
        assertFalse(text.contains("secret-wb"))
        assertTrue(text.contains("wbUserId=***"))
    }

    @Test
    fun `the exception is an IllegalArgumentException subtype with the exact code`() {
        val caughtAsConfig = assertFailsWith<SplitterConfigException> { testConfig(apiKey = "").validateStatic() }
        val caughtAsIae: IllegalArgumentException = assertFailsWith { testConfig(userId = "").validateStatic() }
        assertEquals(ConfigError.API_KEY_BLANK, caughtAsConfig.error)
        assertIs<SplitterConfigException>(caughtAsIae)
        assertEquals(ConfigError.USER_ID_BLANK, caughtAsIae.error)
    }

    private fun assertError(expected: ConfigError, config: WBSplitterConfig): SplitterConfigException {
        val error = assertFailsWith<SplitterConfigException> { config.validateStatic() }
        assertEquals(expected, error.error)
        assertEquals("Invalid WBSplitterConfig: ${expected.name}", error.message)
        return error
    }
}
