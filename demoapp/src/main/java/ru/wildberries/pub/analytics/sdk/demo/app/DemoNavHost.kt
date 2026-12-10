package ru.wildberries.pub.analytics.sdk.demo.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import kotlinx.coroutines.flow.combine
import ru.wildberries.pub.analytics.sdk.demo.config.SdkConfigScreen
import ru.wildberries.pub.analytics.sdk.demo.config.SdkConfigViewModel
import ru.wildberries.pub.analytics.sdk.demo.core.demoViewModel
import ru.wildberries.pub.analytics.sdk.demo.diagnostics.DiagnosticsScreen
import ru.wildberries.pub.analytics.sdk.demo.diagnostics.DiagnosticsViewModel
import ru.wildberries.pub.analytics.sdk.demo.endpoint.EndpointScreen
import ru.wildberries.pub.analytics.sdk.demo.endpoint.EndpointViewModel
import ru.wildberries.pub.analytics.sdk.demo.events.EventsScreen
import ru.wildberries.pub.analytics.sdk.demo.events.EventsViewModel
import ru.wildberries.pub.analytics.sdk.demo.home.HomeActions
import ru.wildberries.pub.analytics.sdk.demo.home.HomeScreen
import ru.wildberries.pub.analytics.sdk.demo.home.HomeViewModel
import ru.wildberries.pub.analytics.sdk.demo.qa.QaHubScreen
import ru.wildberries.pub.analytics.sdk.demo.qa.QaHubViewModel
import ru.wildberries.pub.analytics.sdk.demo.qa.QaSuite
import ru.wildberries.pub.analytics.sdk.demo.qa.RunLogScreen
import ru.wildberries.pub.analytics.sdk.demo.qa.RunLogViewModel
import ru.wildberries.pub.analytics.sdk.demo.qa.fallback.FallbackQaScreen
import ru.wildberries.pub.analytics.sdk.demo.qa.fallback.FallbackQaViewModel
import ru.wildberries.pub.analytics.sdk.demo.qa.loss.LossQaScreen
import ru.wildberries.pub.analytics.sdk.demo.qa.loss.LossQaViewModel
import ru.wildberries.pub.analytics.sdk.demo.qa.scenarioTitle
import ru.wildberries.pub.analytics.sdk.demo.splitter.SplitterScreen
import ru.wildberries.pub.analytics.sdk.demo.splitter.SplitterViewModel

@Composable
fun DemoNavHost(navController: NavHostController, resumedSuite: QaSuite?) {
    val back: () -> Unit = { navController.popBackStack() }
    LaunchedEffect(resumedSuite) {
        if (resumedSuite != null) {
            navController.navigate(QaHubRoute)
            navController.navigate(resumedSuite.route)
            navController.navigate(RunLogRoute(resumedSuite))
        }
    }
    NavHost(navController = navController, startDestination = HomeRoute) {
        composable<HomeRoute> {
            val viewModel = demoViewModel { c ->
                HomeViewModel(
                    repository = c.repository,
                    queueStats = c.queueStats,
                    entries = c.customLogger.entries,
                    requests = c.requestLog.requests,
                    results = c.results.results,
                    periodicSeconds = c.periodicEventSender.intervalSeconds,
                    activeRuns = combine(c.fallback.tracker.active, c.loss.tracker.active) { a, b -> listOfNotNull(a, b) },
                    suiteSizes = c.suiteSizes,
                )
            }
            HomeScreen(
                viewModel = viewModel,
                actions = HomeActions(
                    onEvents = { navController.navigate(EventsRoute) },
                    onConfig = { navController.navigate(SdkConfigRoute) },
                    onEndpoint = { navController.navigate(EndpointRoute) },
                    onDiagnostics = { navController.navigate(DiagnosticsRoute) },
                    onQa = { navController.navigate(QaHubRoute) },
                    onSplitter = { navController.navigate(SplitterRoute) },
                ),
            )
        }
        composable<EventsRoute> { EventsScreen(demoViewModel { EventsViewModel(it.repository) }, back) }
        composable<SdkConfigRoute> { SdkConfigScreen(sdkConfigViewModel(), back) }
        composable<EndpointRoute> { EndpointScreen(demoViewModel { EndpointViewModel(it.repository, it.customLogger.entries) }, back) }
        composable<DiagnosticsRoute> { DiagnosticsScreen(diagnosticsViewModel(), back) }
        composable<SplitterRoute> {
            SplitterScreen(
                demoViewModel { c -> SplitterViewModel(c::createSplitter, formStore = c.splitterFormStore, deviceId = c.deviceId) },
                back,
            )
        }
        composable<QaHubRoute> {
            val viewModel = demoViewModel { c ->
                QaHubViewModel(
                    c.results.results,
                    listOf(c.fallback.tracker, c.loss.tracker),
                    c.suiteSizes
                )
            }
            QaHubScreen(viewModel, back) { suite -> navController.navigate(suite.route) }
        }
        composable<FallbackQaRoute> {
            val viewModel = demoViewModel { c -> FallbackQaViewModel(c.fallback, c.results.results) { c.results.clear(QaSuite.FALLBACK) } }
            FallbackQaScreen(viewModel, back) { navController.navigate(RunLogRoute(QaSuite.FALLBACK)) }
        }
        composable<LossQaRoute> {
            val viewModel = demoViewModel { c ->
                LossQaViewModel(c.loss, c.repository, c.queueStats, c.results.results) { c.results.clear(QaSuite.LOSS) }
            }
            LossQaScreen(viewModel, back) { navController.navigate(RunLogRoute(QaSuite.LOSS)) }
        }
        composable<RunLogRoute> { entry ->
            val suite = entry.toRoute<RunLogRoute>().suite
            val viewModel = demoViewModel { c ->
                RunLogViewModel(
                    c.tracker(suite),
                    c.customLogger.entries,
                    c.requestLog.requests,
                    c.runActions(suite)
                )
            }
            RunLogScreen(viewModel, suite, titleOf = { name -> suite.scenarioTitle(name) }, onBack = back)
        }
    }
}

@Composable
private fun sdkConfigViewModel(): SdkConfigViewModel =
    demoViewModel { c -> SdkConfigViewModel(c.repository, c.customLogger, c.customLoggerSwitch, c.loggerConfigEvents) }

@Composable
private fun diagnosticsViewModel(): DiagnosticsViewModel =
    demoViewModel { c ->
        DiagnosticsViewModel(
            c.customLogger,
            c.defaultLogger,
            c.customLoggerSwitch.enabledFlow,
            c.loggerConfigEvents
        )
    }

private val QaSuite.route: Any
    get() = when (this) {
        QaSuite.FALLBACK -> FallbackQaRoute
        QaSuite.LOSS -> LossQaRoute
    }
