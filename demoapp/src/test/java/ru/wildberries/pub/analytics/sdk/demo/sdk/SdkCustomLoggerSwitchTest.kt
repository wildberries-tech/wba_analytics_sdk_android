package ru.wildberries.pub.analytics.sdk.demo.sdk

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import ru.wildberries.pub.analytics.sdk.demo.core.SdkLogger
import ru.wildberries.pub.analytics.wbAnalytics2CustomLogger

class SdkCustomLoggerSwitchTest {

    @Test
    fun togglingUpdatesGlobalCustomLogger() {
        wbAnalytics2CustomLogger.shouldBeNull()

        val logger = SdkLogger()
        val switch = SdkCustomLoggerSwitch(logger)
        try {
            switch.enabledFlow.value shouldBe false
            wbAnalytics2CustomLogger.shouldBeNull()

            switch.setEnabled(true)
            switch.enabledFlow.value shouldBe true
            wbAnalytics2CustomLogger shouldBe logger

            switch.setEnabled(false)
            switch.enabledFlow.value shouldBe false
            wbAnalytics2CustomLogger.shouldBeNull()
        } finally {
            wbAnalytics2CustomLogger = null
        }
    }
}
