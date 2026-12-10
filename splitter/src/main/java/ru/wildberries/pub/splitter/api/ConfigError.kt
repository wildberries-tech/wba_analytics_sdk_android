package ru.wildberries.pub.splitter.api

/** Machine-readable cause of a [WBSplitterConfig] validation failure; map it to localized host text. */
public enum class ConfigError {
    API_KEY_BLANK,
    API_KEY_UNSAFE,
    USER_ID_BLANK,
    USER_ID_UNSAFE,
    WB_USER_ID_UNSAFE,
    APP_VERSION_UNSAFE,
    FETCH_URL_INVALID,
    FETCH_URL_WRONG_PATH,
}
