package ru.wildberries.pub.analytics

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

internal class LogLevelTest {

    @Test
    fun priorityEqualsOrdinalAndIsMonotone() {
        LogLevel.entries.forEachIndexed { index, level ->
            level.priority shouldBe index
            level.ordinal shouldBe level.priority
        }

        LogLevel.entries.zipWithNext { lower, higher -> (lower.priority < higher.priority) shouldBe true }
    }

    @Test
    fun includesFollowsPriorityRelationOnRepresentativePairs() {
        LogLevel.DEBUG.includes(LogLevel.FATAL) shouldBe true
        LogLevel.DEBUG.includes(LogLevel.INFO) shouldBe true
        // OFF has the lowest priority, so any non-OFF threshold includes it.
        LogLevel.DEBUG.includes(LogLevel.OFF) shouldBe true
        LogLevel.WARN.includes(LogLevel.DEBUG) shouldBe false
        LogLevel.OFF.includes(LogLevel.FATAL) shouldBe false

        LogLevel.entries.zipWithNext { lower, higher ->
            higher.includes(lower) shouldBe true
            lower.includes(higher) shouldBe false
        }
    }
}
