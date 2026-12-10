package ru.wildberries.pub.analytics.sdk.demo.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Monotonic revision for logger-config changes that are invisible to the reactive logger flows,
 * for example the platform strategy level derived from the `log.tag.WBA2` system property.
 * Consumers combine [revisions] with their reactive inputs and recompute on every bump.
 */
class LoggerConfigEvents {

    private val revision = MutableStateFlow(0L)

    val revisions: StateFlow<Long> = revision.asStateFlow()

    fun notifyChanged() {
        revision.update { it + 1 }
    }
}
