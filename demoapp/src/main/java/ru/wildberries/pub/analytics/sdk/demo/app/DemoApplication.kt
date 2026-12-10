package ru.wildberries.pub.analytics.sdk.demo.app

import android.app.Application
import ru.wildberries.pub.analytics.sdk.demo.qa.QaSuite

class DemoApplication : Application() {

    lateinit var container: AppContainer
        private set

    private var resumedSuite: QaSuite? = null

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.customLoggerSwitch.setEnabled(true)
        container.periodicEventSender
        resumedSuite = container.resumePending()
    }

    /** Набор, прогон которого продолжился после перезапуска; отдаётся один раз. */
    fun takeResumedSuite(): QaSuite? = resumedSuite.also { resumedSuite = null }
}
