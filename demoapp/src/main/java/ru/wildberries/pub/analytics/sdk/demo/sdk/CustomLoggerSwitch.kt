package ru.wildberries.pub.analytics.sdk.demo.sdk

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.wildberries.pub.analytics.WBAnalytics2Logger
import ru.wildberries.pub.analytics.wbAnalytics2CustomLogger

interface CustomLoggerSwitch {
    val enabledFlow: StateFlow<Boolean>

    fun setEnabled(enabled: Boolean)
}

class SdkCustomLoggerSwitch(
    private val logger: WBAnalytics2Logger,
) : CustomLoggerSwitch {

    private val state = MutableStateFlow(wbAnalytics2CustomLogger != null)

    override val enabledFlow: StateFlow<Boolean> = state.asStateFlow()

    override fun setEnabled(enabled: Boolean) {
        state.value = enabled
        wbAnalytics2CustomLogger = if (enabled) logger else null
    }
}
