package ru.wildberries.pub.analytics.sdk.demo.splitter

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import ru.wildberries.pub.analytics.sdk.demo.MainDispatcherExtension
import ru.wildberries.pub.analytics.sdk.demo.R
import ru.wildberries.pub.splitter.api.ConfigError
import ru.wildberries.pub.splitter.api.SplitterConfigException
import ru.wildberries.pub.splitter.api.SplitterFetchError
import ru.wildberries.pub.splitter.api.SplitterFetchResult
import ru.wildberries.pub.splitter.api.SplitterFetchState
import ru.wildberries.pub.splitter.api.WBSplitter
import ru.wildberries.pub.splitter.api.WBSplitterConfig

/** Smoke wiring of [SplitterViewModel]; the SDK contract is covered by the splitter test suite. */
@OptIn(ExperimentalCoroutinesApi::class)
class SplitterViewModelTest {

    @JvmField
    @RegisterExtension
    val main = MainDispatcherExtension(UnconfinedTestDispatcher())

    private val fake = FakeSplitter()
    private val capturedConfigs = mutableListOf<WBSplitterConfig>()

    private fun viewModel(
        initialState: SplitterUiState = SplitterUiState(apiKey = VALID_API_KEY, userId = VALID_USER_ID),
        formStore: SplitterFormStore = SplitterFormStore.NoOp,
        createSplitter: (WBSplitterConfig) -> WBSplitter = { fake },
    ): SplitterViewModel = SplitterViewModel(
        { config ->
            capturedConfigs += config
            createSplitter(config)
        },
        initialState,
        formStore,
    )

    @Test
    fun instanceIsCreatedOnceOnFirstOpenWithValidForm() = runTest(main.dispatcher) {
        val vm = viewModel()

        vm.state.value.isCreated shouldBe true
        vm.state.value.status shouldBe "Инстанс готов"
        vm.state.value.fetchState shouldBe SplitterFetchState.Idle
        val config = capturedConfigs.single()
        config.apiKey shouldBe VALID_API_KEY
        config.fetchUrl shouldBe SPLITTER_STAGE_URL
        config.userId shouldBe VALID_USER_ID
        config.appVersion shouldBe "7.4.3000"
        config.wbUserId.shouldBeNull()
    }

    @Test
    fun blankUserIdFallsBackToDeviceId() = runTest(main.dispatcher) {
        listOf("", "   ").forEach { value ->
            val vm = viewModel(initialState = SplitterUiState(apiKey = VALID_API_KEY, userId = value))

            vm.state.value.isCreated shouldBe true
            vm.state.value.error.shouldBeNull()
            capturedConfigs.last().userId.shouldBeNull()
        }
    }

    @Test
    fun explicitUserIdIsTrimmed() = runTest(main.dispatcher) {
        val vm = viewModel()

        vm.onUserId("  $VALID_USER_ID  ")
        vm.onRecreateInstance()

        capturedConfigs.last().userId shouldBe VALID_USER_ID
    }

    @Test
    fun recreateInstanceUsesTheCurrentForm() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.onApiKey("second-key")
        vm.onRecreateInstance()

        capturedConfigs.size shouldBe 2
        capturedConfigs.last().apiKey shouldBe "second-key"
        vm.state.value.status shouldBe "Инстанс готов"
    }

    @Test
    fun requestFetchesWithoutOptimisticStatus() = runTest(main.dispatcher) {
        val vm = viewModel()
        vm.state.value.propertiesJson shouldBe EMPTY_GROUPS

        vm.onRequestFetch()

        fake.fetchRequests shouldBe 1
        vm.state.value.status shouldBe "Инстанс готов"
        vm.state.value.fetchState shouldBe SplitterFetchState.Idle

        fake.properties.value = mapOf("common" to mapOf("ab_sdk" to "eleven"))
        vm.state.value.propertiesJson shouldBe """
            {
              "common": {
                "ab_sdk": "eleven"
              }
            }
        """.trimIndent()
    }

    @Test
    fun formIsRestoredAndPersisted() = runTest(main.dispatcher) {
        val store = FakeFormStore(
            SplitterFormSnapshot(
                apiKey = "saved-key",
                fetchUrl = "https://saved.example/v2/result",
                userId = VALID_USER_ID,
                wbUserId = "987654321",
                appVersion = "1.2.3",
            )
        )
        val vm = viewModel(formStore = store)

        vm.state.value.apiKey shouldBe "saved-key"
        capturedConfigs.single().wbUserId shouldBe "987654321"

        vm.onUserId("42")
        vm.onRecreateInstance()
        store.saved?.userId shouldBe "42"
    }

    @Test
    fun keyCheckRendersQuotedValueAndNull() = runTest(main.dispatcher) {
        val vm = viewModel()

        vm.onCheckProperty()
        vm.state.value.keyCheckResult shouldBe "ab_sdk: null"

        fake.properties.value = mapOf("common" to mapOf("ab_sdk" to "eleven"))
        vm.onCheckProperty()
        vm.state.value.keyCheckResult shouldBe "ab_sdk: \"eleven\""
    }

    @Test
    fun nonConfigFailureReportsGenericTextWithoutLeakingCause() = runTest(main.dispatcher) {
        val vm = viewModel { _ -> throw IllegalStateException("sensitive-host-detail") }

        vm.state.value.isCreated shouldBe false
        vm.state.value.error shouldBe "Некорректная конфигурация splitter"
        vm.state.value.error!!.contains("sensitive-host-detail") shouldBe false
    }

    @Test
    fun loadingThenSkippedFreshCacheMapsToFreshCacheStatus() = runTest(main.dispatcher) {
        val vm = viewModel()

        fake.fetchStates.value = SplitterFetchState.Loading(1)
        vm.state.value.fetchState shouldBe SplitterFetchState.Loading(1)
        vm.state.value.statusRes() shouldBe R.string.splitter_status_loading

        fake.fetchStates.value = SplitterFetchState.Done(1, SplitterFetchResult.SkippedFreshCache)
        vm.state.value.fetchState shouldBe
            SplitterFetchState.Done(1, SplitterFetchResult.SkippedFreshCache)
        vm.state.value.statusRes() shouldBe R.string.splitter_status_fresh_cache
    }

    @Test
    fun failureKeepsReadyStatusAndCarriesTheError() = runTest(main.dispatcher) {
        val vm = viewModel()
        val failed = SplitterFetchState.Done(
            1,
            SplitterFetchResult.Failure(SplitterFetchError.Unauthorized),
        )

        fake.fetchStates.value = failed

        vm.state.value.fetchState shouldBe failed
        vm.state.value.statusRes() shouldBe R.string.splitter_status_ready
        vm.state.value.status shouldBe "Инстанс готов"
    }

    /** D1 regression: identical failures stay observable because the attempt id differs. */
    @Test
    fun repeatedIdenticalFailuresAreBothObserved() = runTest(main.dispatcher) {
        val vm = viewModel()
        val observed = mutableListOf<SplitterFetchState>()
        val job = launch(main.dispatcher) { vm.state.collect { observed += it.fetchState } }

        val first = SplitterFetchState.Done(
            1,
            SplitterFetchResult.Failure(SplitterFetchError.Unauthorized),
        )
        val second = SplitterFetchState.Done(
            2,
            SplitterFetchResult.Failure(SplitterFetchError.Unauthorized),
        )
        fake.fetchStates.value = first
        fake.fetchStates.value = second
        job.cancel()

        observed.filterIsInstance<SplitterFetchState.Done>() shouldBe listOf(first, second)
    }

    @Test
    fun configEditClearsStaleConfigError() = runTest(main.dispatcher) {
        val vm = viewModel { throw SplitterConfigException(ConfigError.API_KEY_BLANK) }
        vm.state.value.isCreated shouldBe false
        vm.state.value.error shouldBe "API-ключ не заполнен"

        vm.onApiKey("filled-key")

        vm.state.value.error.shouldBeNull()
    }

    @Test
    fun configEditResetsFetchStateToIdle() = runTest(main.dispatcher) {
        val vm = viewModel()
        fake.fetchStates.value = SplitterFetchState.Done(
            1,
            SplitterFetchResult.Failure(SplitterFetchError.Network),
        )
        vm.state.value.fetchState shouldBe
            SplitterFetchState.Done(1, SplitterFetchResult.Failure(SplitterFetchError.Network))

        vm.onApiKey("second-key")

        vm.state.value.fetchState shouldBe SplitterFetchState.Idle
    }

    /** Same identity replays its current Done on recreate; the attempt is honest shared state. */
    @Test
    fun recreateReplaysCurrentDoneForSameIdentity() = runTest(main.dispatcher) {
        val vm = viewModel()
        val done = SplitterFetchState.Done(
            1,
            SplitterFetchResult.Failure(SplitterFetchError.Unauthorized),
        )
        fake.fetchStates.value = done
        vm.state.value.fetchState shouldBe done

        vm.onApiKey("second-key")
        vm.onRecreateInstance()

        capturedConfigs.size shouldBe 2
        vm.state.value.isCreated shouldBe true
        vm.state.value.fetchState shouldBe done
    }

    /** Every SDK config cause has its own Russian text; the SDK matrix is covered in :splitter. */
    @Test
    fun configErrorsAreLocalized() {
        val expected = mapOf(
            ConfigError.API_KEY_BLANK to "API-ключ не заполнен",
            ConfigError.API_KEY_UNSAFE to "API-ключ: только латиница, цифры, точка, дефис, подчёркивание",
            ConfigError.USER_ID_BLANK to "User ID не заполнен",
            ConfigError.USER_ID_UNSAFE to "User ID: только печатные ASCII-символы",
            ConfigError.WB_USER_ID_UNSAFE to "WB User ID: только печатные ASCII-символы",
            ConfigError.APP_VERSION_UNSAFE to "App Version: только печатные ASCII-символы",
            ConfigError.FETCH_URL_INVALID to "URL должен быть абсолютным HTTPS-адресом",
            ConfigError.FETCH_URL_WRONG_PATH to "URL должен заканчиваться на /v2/result",
        )

        ConfigError.entries.forEach { it.toRuText() shouldBe expected.getValue(it) }
    }
}

private class FakeFormStore(initial: SplitterFormSnapshot? = null) : SplitterFormStore {

    var saved: SplitterFormSnapshot? = initial
        private set

    override fun load(): SplitterFormSnapshot? = saved

    override fun save(snapshot: SplitterFormSnapshot) {
        saved = snapshot
    }
}

private const val VALID_API_KEY = "test-key"
private const val VALID_USER_ID = "123456789"

private class FakeSplitter : WBSplitter {

    var fetchRequests: Int = 0
    val fetchStates = MutableStateFlow<SplitterFetchState>(SplitterFetchState.Idle)
    val properties = MutableStateFlow<Map<String, Map<String, String>>>(emptyMap())

    override fun requestPropertiesFetch(): Long {
        fetchRequests++
        return fetchRequests.toLong()
    }

    override fun observeFetchState(): StateFlow<SplitterFetchState> = fetchStates

    override fun observeProperties(): Flow<Map<String, Map<String, String>>> = properties

    override fun observePropertiesForType(type: String): Flow<Map<String, String>> =
        MutableStateFlow(properties.value[type].orEmpty())

    override fun observeProperty(type: String, key: String): Flow<String?> =
        MutableStateFlow(properties.value[type]?.get(key))

    override suspend fun getProperties(type: String): Map<String, String>? = properties.value[type]

    override suspend fun getProperty(type: String, key: String): String? = properties.value[type]?.get(key)
}
