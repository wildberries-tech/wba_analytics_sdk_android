package ru.wildberries.pub.splitter.api

/**
 * Thrown by the top-level `WBSplitter(...)` factory for an invalid config; [error] is the single
 * cause and the message carries no field values.
 */
public class SplitterConfigException(
    public val error: ConfigError,
) : IllegalArgumentException("Invalid WBSplitterConfig: " + error.name)
