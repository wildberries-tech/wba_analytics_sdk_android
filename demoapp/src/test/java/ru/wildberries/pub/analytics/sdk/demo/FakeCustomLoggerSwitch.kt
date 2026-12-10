package ru.wildberries.pub.analytics.sdk.demo

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.wildberries.pub.analytics.sdk.demo.sdk.CustomLoggerSwitch

class FakeCustomLoggerSwitch(initial: Boolean = true) : CustomLoggerSwitch {

    val calls = mutableListOf<Boolean>()

    private val state = MutableStateFlow(initial)

    override val enabledFlow: StateFlow<Boolean> = state.asStateFlow()

    override fun setEnabled(enabled: Boolean) {
        state.value = enabled
        calls += enabled
    }
}
