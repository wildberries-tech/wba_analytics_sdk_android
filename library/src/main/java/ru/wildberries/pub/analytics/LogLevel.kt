package ru.wildberries.pub.analytics

public enum class LogLevel(public val priority: Int) {
    OFF(priority = 0),
    FATAL(priority = 1),
    ERROR(priority = 2),
    WARN(priority = 3),
    INFO(priority = 4),
    DEBUG(priority = 5),
    ;

    public fun includes(other: LogLevel): Boolean =
        this != OFF && this.priority >= other.priority
}
