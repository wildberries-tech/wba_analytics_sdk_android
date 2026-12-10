package ru.wildberries.pub.splitter.impl

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.ConnectionPool
import ru.wildberries.pub.splitter.impl.data.SplitterDatabase
import ru.wildberries.pub.splitter.impl.data.SplitterPropertyDao
import ru.wildberries.pub.splitter.impl.data.SplitterRemoteDataSource
import ru.wildberries.pub.splitter.impl.data.SplitterRepository

internal class SplitterContainer private constructor(
    context: Context,
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clock: () -> Long = System::currentTimeMillis,
) {

    private val appContext: Context = context.applicationContext

    private val repositoryInstance: SplitterRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        SplitterRepository(dao = dao(), scope = scope, clock = clock)
    }

    fun dao(): SplitterPropertyDao = SplitterDatabase.getInstance(appContext).splitterPropertyDao()

    fun repository(): SplitterRepository = repositoryInstance

    fun logger(withSystemLogs: Boolean, tag: String?): SplitterLogger =
        if (withSystemLogs) SystemSplitterLogger(tag) else NoOpSplitterLogger()

    fun remote(logger: SplitterLogger, pool: ConnectionPool?): SplitterRemoteDataSource =
        SplitterRemoteDataSource(logger, connectionPool = pool)

    companion object {

        @Volatile
        private var instance: SplitterContainer? = null

        fun getInstance(context: Context): SplitterContainer =
            instance ?: synchronized(this) {
                instance ?: SplitterContainer(context).also { instance = it }
            }
    }
}
